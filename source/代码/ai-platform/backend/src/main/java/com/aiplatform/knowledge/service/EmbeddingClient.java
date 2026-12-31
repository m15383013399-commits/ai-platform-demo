package com.aiplatform.knowledge.service;

import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.config.EmbeddingProperties;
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
 * 向量化客户端：调用 OpenAI 兼容 /embeddings 接口（本地 Ollama bge-m3 默认）。
 * 不做失败重试，由调用方决定降级（检索回退 BM25）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmbeddingClient {

    private final EmbeddingProperties props;
    private final ObjectMapper om;

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public boolean enabled() {
        return props.isEnabled() && StringUtils.hasText(props.getBaseUrl()) && StringUtils.hasText(props.getModel());
    }

    public String model() {
        return props.getModel();
    }

    public float[] embed(String text) {
        List<float[]> list = embedBatch(List.of(text == null ? "" : text));
        if (list.isEmpty()) {
            throw new BizException("向量服务返回为空");
        }
        return list.get(0);
    }

    /** 批量向量化，返回顺序与入参一致 */
    public List<float[]> embedBatch(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        if (!enabled()) {
            throw new BizException("向量服务未启用");
        }
        String url = endpoint(props.getBaseUrl());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", props.getModel());
        body.put("input", texts);
        String json;
        try {
            json = om.writeValueAsString(body);
        } catch (Exception e) {
            throw new BizException("构造向量请求失败");
        }
        HttpRequest.Builder rb;
        try {
            rb = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.max(5, props.getTimeoutSeconds())))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new BizException("向量服务地址不合法：" + props.getBaseUrl());
        }
        if (StringUtils.hasText(props.getApiKey())) {
            rb.header("Authorization", "Bearer " + props.getApiKey());
        }

        HttpResponse<String> resp;
        try {
            resp = http.send(rb.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.net.http.HttpTimeoutException e) {
            throw new BizException("向量服务超时，请稍后重试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("向量调用被中断");
        } catch (Exception e) {
            log.warn("embedding request failed: {}", e.toString());
            throw new BizException("无法连接向量服务（" + url + "），请确认已启动向量服务");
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
            throw new BizException("向量服务返回错误（HTTP " + resp.statusCode() + "）：" + (msg.isBlank() ? "未知错误" : msg));
        }

        List<float[]> out = new ArrayList<>();
        JsonNode data = root.path("data");
        if (data.isArray()) {
            List<IndexedEmbedding> indexed = new ArrayList<>();
            int i = 0;
            for (JsonNode item : data) {
                JsonNode emb = item.path("embedding");
                if (!emb.isArray() || emb.isEmpty()) {
                    i++;
                    continue;
                }
                float[] vec = new float[emb.size()];
                for (int k = 0; k < emb.size(); k++) {
                    vec[k] = (float) emb.get(k).asDouble();
                }
                indexed.add(new IndexedEmbedding(item.path("index").asInt(i), vec));
                i++;
            }
            indexed.sort(Comparator.comparingInt(IndexedEmbedding::index));
            for (IndexedEmbedding ie : indexed) {
                out.add(ie.vector());
            }
        } else if (root.path("embeddings").isArray()) {
            // 兼容 Ollama 原生 /api/embed 返回结构
            for (JsonNode emb : root.path("embeddings")) {
                if (!emb.isArray()) {
                    continue;
                }
                float[] vec = new float[emb.size()];
                for (int k = 0; k < emb.size(); k++) {
                    vec[k] = (float) emb.get(k).asDouble();
                }
                out.add(vec);
            }
        }
        if (out.size() != texts.size()) {
            throw new BizException("向量服务返回条数不一致（请求 " + texts.size() + " 条，返回 " + out.size() + " 条）");
        }
        return out;
    }

    /** baseUrl → /embeddings 完整地址（OpenAI 兼容） */
    static String endpoint(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith("/embeddings")) {
            return b;
        }
        if (b.endsWith("/v1")) {
            return b + "/embeddings";
        }
        return b + "/v1/embeddings";
    }

    private record IndexedEmbedding(int index, float[] vector) {}
}
