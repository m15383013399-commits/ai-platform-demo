package com.aiplatform.knowledge.service;

import com.aiplatform.ai.entity.AiModel;
import com.aiplatform.ai.service.AiClient;
import com.aiplatform.ai.service.AiModelService;
import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.config.QueryRewriteProperties;
import com.aiplatform.observe.context.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 单轮查询改写：检索前调对话模型（默认模型）把口语化 / 不完整的问题改写成 1~2 条更适合检索的查询。
 * 原问题始终保留并参与召回；模型未配置、超时、报错或输出不可用时降级为原问题检索，不阻断主流程。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QueryRewriteService {

    private static final int MAX_TOKENS = 160;

    private static final String SYSTEM_PROMPT = """
            你是企业知识库的检索查询改写助手。用户会给出一个口语化或表述不完整的问题，请把它改写为 1~2 条更适合关键词与语义检索的查询。
            要求：
            1. 保留原问题的全部意图和约束条件，不得编造问题中没有的信息；
            2. 补全省略的规范表述或同义术语（如把口语说法改成书面术语，补充常见同义词），但不要引入新的业务对象或限定条件；
            3. 如果问题里有无法确定的指代（如「这个」「它」「该流程」），不要猜测对象去替换，保留原词或只改写其余部分；
            4. 去掉「请问」「那个」「一下」等口语词；
            5. 每条改写单独一行，不要编号、不要解释、不要重复输出原问题、不要加任何前后缀；
            6. 使用简体中文，每条不超过 40 字。
            """;

    /** 改写结果：applied=true 表示至少生成了 1 条改写；note 为降级原因（正常时为 null） */
    public record RewriteResult(boolean applied, List<String> queries, String model, String note) {
        public static RewriteResult skipped(String note) {
            return new RewriteResult(false, List.of(), null, note);
        }
    }

    private final QueryRewriteProperties props;
    private final AiClient aiClient;
    private final AiModelService aiModelService;

    public boolean enabled() {
        return props.isEnabled();
    }

    /** 改写查询；任何失败都返回 applied=false + note，不抛异常 */
    public RewriteResult rewrite(String query) {
        if (!props.isEnabled()) {
            return RewriteResult.skipped(null);
        }
        if (!StringUtils.hasText(query)) {
            return RewriteResult.skipped(null);
        }
        try (TraceContext.Span sp = TraceContext.span("QUERY_REWRITE", "查询改写")) {
            AiModel cfg;
            try {
                cfg = aiModelService.requireDefault();
            } catch (BizException e) {
                sp.status("SKIPPED").error(e.getMessage());
                return RewriteResult.skipped("查询改写已跳过：" + e.getMessage());
            }
            int timeout = Math.max(1, props.getTimeoutSeconds());
            long t0 = System.currentTimeMillis();
            try {
                // 推理模型（Qwen3 等）默认会先输出思考内容，160 tokens 常被推理占满导致正文为空，改写场景关闭思考
                AiClient.ChatResult res = aiClient.chat(cfg, AiClient.messages(SYSTEM_PROMPT, query), MAX_TOKENS, 0.2, timeout, true);
                List<String> queries = parse(res.content(), query);
                TraceContext.Ctx ctx = TraceContext.current();
                if (ctx != null) {
                    ctx.addTokens(res.promptTokens(), res.completionTokens());
                }
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("model", cfg.getModel());
                detail.put("rewritten", queries);
                detail.put("durationMs", System.currentTimeMillis() - t0);
                detail.put("promptTokens", res.promptTokens());
                detail.put("completionTokens", res.completionTokens());
                sp.detail(detail);
                if (queries.isEmpty()) {
                    sp.status("SKIPPED");
                    return new RewriteResult(false, List.of(), cfg.getName(), "查询改写未返回有效结果，已按原问题检索");
                }
                return new RewriteResult(true, queries, StringUtils.hasText(cfg.getName()) ? cfg.getName() : cfg.getModel(), null);
            } catch (Exception e) {
                log.warn("query rewrite failed, fallback to original query: {}", e.getMessage());
                sp.status("ERROR").error(e.getMessage());
                String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                return RewriteResult.skipped("查询改写失败，已按原问题检索：" + msg);
            }
        }
    }

    /** 解析模型输出：按行拆分、去编号/引号/前后缀、去重、过滤原问题与过短行，最多 maxQueries 条 */
    List<String> parse(String content, String original) {
        if (!StringUtils.hasText(content)) {
            return List.of();
        }
        String originKey = norm(original);
        Set<String> seen = new HashSet<>();
        seen.add(originKey);
        int maxQueries = Math.max(1, props.getMaxQueries());
        int maxChars = Math.max(10, props.getMaxChars());
        List<String> out = new ArrayList<>();
        for (String raw : content.split("\\r?\\n")) {
            String line = raw == null ? "" : raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            line = line.replaceFirst("^\\s*(?:[-*•·]|\\d+\\s*[.、)）:：]|[①②③④⑤])\\s*", "");
            line = line.replaceFirst("^(?:改写\\s*\\d*|查询\\s*\\d*|问题\\s*\\d*)\\s*[:：]\\s*", "");
            line = line.replaceAll("^[\"'“”‘’《》]+|[\"'“”‘’《》]+$", "").trim();
            if (line.length() < 2) {
                continue;
            }
            if (line.length() > maxChars) {
                line = line.substring(0, maxChars).trim();
            }
            String key = norm(line);
            if (key.isEmpty() || key.equals(originKey) || !seen.add(key)) {
                continue;
            }
            out.add(line);
            if (out.size() >= maxQueries) {
                break;
            }
        }
        return out;
    }

    private static String norm(String s) {
        if (s == null) {
            return "";
        }
        return s.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{P}\\p{S}]+", "");
    }
}
