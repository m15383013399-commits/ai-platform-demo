package com.aiplatform.knowledge.service;

import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.config.EmbeddingProperties;
import com.aiplatform.knowledge.config.RerankProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 重排客户端：调用本地向量服务的 /v1/rerank（Cohere / Jina 兼容协议，bge-reranker-base 交叉编码）。
 * 不做失败重试，由调用方决定降级（重排失败回退融合排序）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RerankClient {

    private static final int MAX_DOC_CHARS = 2000;

    private final RerankProperties props;
    private final EmbeddingProperties embeddingProps;
    private final ObjectMapper om;

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    /** 重排结果：index 为文档在入参列表中的下标，score 为 0~1 相关度 */
    public record RerankHit(int index, double score) {}

    public boolean enabled() {
        return props.isEnabled() && StringUtils.hasText(model()) && StringUtils.hasText(baseUrl());
    }

    public String model() {
        return props.getModel();
    }

    public int candidates() {
        return Math.max(2, props.getCandidates());
    }

    /** 未单独配置重排地址时复用向量服务地址（同一容器提供 /v1/embeddings 与 /v1/rerank） */
    public String baseUrl() {
        String b = props.getBaseUrl();
        if (!StringUtils.hasText(b)) {
            b = embeddingProps.getBaseUrl();
        }
        return b == null ? "" : b.trim();
    }

    /**
     * 对候选文档重排，返回按相关度降序的前 topN 条（含原始下标）。
     * 任一步失败抛出 BizException，由调用方降级。
     */
    public List<RerankHit> rerank(String query, List<String> documents, int topN) {
        if (!enabled()) {
            throw new BizException("重排服务未启用");
        }
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        String url = endpoint(baseUrl());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model());
        body.put("query", query == null ? "" : query);
        List<String> docs = new ArrayList<>(documents.size());
        for (String d : documents) {
            String t = d == null ? "" : d;
            docs.add(t.length() > MAX_DOC_CHARS ? t.substring(0, MAX_DOC_CHARS) : t);
        }
        body.put("documents", docs);
        if (topN > 0) {
            body.put("top_n", Math.min(topN, docs.size()));
        }
        String json;
        try {
            json = om.writeValueAsString(body);
        } catch (Exception e) {
            throw new BizException("构造重排请求失败");
        }
        HttpRequest.Builder rb;
        try {
            rb = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.max(1, props.getTimeoutSeconds())))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new BizException("重排服务地址不合法：" + baseUrl());
        }

        HttpResponse<String> resp;
        try {
            resp = http.send(rb.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.net.http.HttpTimeoutException e) {
            throw new BizException("重排服务超时（" + props.getTimeoutSeconds() + "s）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("重排调用被中断");
        } catch (Exception e) {
            log.warn("rerank request failed: {}", e.toString());
            throw new BizException("无法连接重排服务（" + url + "）");
        }

        JsonNode root;
        try {
            root = om.readTree(resp.body() == null ? "" : resp.body());
        } catch (Exception e) {
            root = om.createObjectNode();
        }
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            String msg = root.path("error").path("message").asText("");
            if (msg.isBlank()) {
                msg = root.path("message").asText("");
            }
            if (msg.isBlank()) {
                msg = resp.body() == null ? "" : resp.body().replaceAll("\\s+", " ");
            }
            if (msg.length() > 200) {
                msg = msg.substring(0, 200) + "…";
            }
            throw new BizException("重排服务返回错误（HTTP " + resp.statusCode() + "）：" + (msg.isBlank() ? "未知错误" : msg));
        }

        List<RerankHit> hits = new ArrayList<>();
        JsonNode results = root.path("results");
        if (results.isArray()) {
            for (JsonNode item : results) {
                int idx = item.path("index").asInt(-1);
                if (idx < 0 || idx >= documents.size()) {
                    continue;
                }
                double score = item.path("relevance_score").asDouble(Double.NaN);
                if (Double.isNaN(score)) {
                    continue;
                }
                // 归一化到 0~1（不同实现可能返回 logit 或已归一化分数）
                if (score > 1.0 || score < 0.0) {
                    score = 1.0 / (1.0 + Math.exp(-score));
                }
                hits.add(new RerankHit(idx, score));
            }
        }
        if (hits.isEmpty()) {
            throw new BizException("重排服务返回为空或格式不正确");
        }
        hits.sort(Comparator.comparingDouble(RerankHit::score).reversed().thenComparingInt(RerankHit::index));
        if (topN > 0 && hits.size() > topN) {
            return new ArrayList<>(hits.subList(0, topN));
        }
        return hits;
    }

    /** baseUrl → /rerank 完整地址（Cohere / Jina 兼容：/v1/rerank） */
    static String endpoint(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith("/rerank")) {
            return b;
        }
        if (b.endsWith("/v1")) {
            return b + "/rerank";
        }
        return b + "/v1/rerank";
    }
}
