package com.aiplatform.ai.service;

import com.aiplatform.ai.entity.AiModel;
import com.aiplatform.common.BizException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * OpenAI 兼容 chat 接口客户端（非流式）。
 * baseUrl 示例：https://api.deepseek.com 或 https://api.deepseek.com/v1 —— 统一拼 /chat/completions。
 * 支持 tools / tool_calls（M3 工具调用）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(90);

    private final ObjectMapper om;
    private final HttpClient http = HttpClient.newBuilder()
            // 固定 HTTP/1.1：部分 OpenAI 兼容网关对 http 明文端口的 h2c 升级请求会丢失请求体（返回 400 空 body）
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(CONNECT_TIMEOUT)
            .build();

    /** 模型发起的一次工具调用（arguments 为模型输出的 JSON 字符串） */
    public record ToolCall(String id, String name, String arguments) {}

    public record ChatResult(String content, String model, int promptTokens, int completionTokens, List<ToolCall> toolCalls) {
        public ChatResult(String content, String model, int promptTokens, int completionTokens) {
            this(content, model, promptTokens, completionTokens, List.of());
        }
    }

    /** 调一次对话（普通消息）；异常统一转成 BizException（不泄露 key） */
    public ChatResult chat(AiModel cfg, List<Map<String, String>> messages, Integer maxTokens, Double temperature) {
        return chatWithTools(cfg, copyMessages(messages), null, null, maxTokens, temperature, REQUEST_TIMEOUT, null);
    }

    /** 带自定义超时的对话调用（查询改写等对延迟敏感的场景，超时按秒计） */
    public ChatResult chat(AiModel cfg, List<Map<String, String>> messages, Integer maxTokens, Double temperature, int timeoutSeconds) {
        Duration timeout = timeoutSeconds > 0 ? Duration.ofSeconds(timeoutSeconds) : REQUEST_TIMEOUT;
        return chatWithTools(cfg, copyMessages(messages), null, null, maxTokens, temperature, timeout, null);
    }

    /**
     * 带自定义超时与「关闭思考」的对话调用：Qwen3 等推理模型在查询改写这类短输出场景会先用推理内容吃满 max_tokens，
     * 导致 content 为空（finish_reason=length）；此时传 chat_template_kwargs.enable_thinking=false 关闭思考。
     * 仅对模型名含 qwen 的配置生效，其它供应商保持原请求不变。
     */
    public ChatResult chat(AiModel cfg, List<Map<String, String>> messages, Integer maxTokens, Double temperature, int timeoutSeconds, boolean disableThinking) {
        Duration timeout = timeoutSeconds > 0 ? Duration.ofSeconds(timeoutSeconds) : REQUEST_TIMEOUT;
        Map<String, Object> extraBody = null;
        String model = cfg.getModel();
        if (disableThinking && model != null && model.toLowerCase(Locale.ROOT).contains("qwen")) {
            extraBody = Map.of("chat_template_kwargs", Map.of("enable_thinking", false));
        }
        return chatWithTools(cfg, copyMessages(messages), null, null, maxTokens, temperature, timeout, extraBody);
    }

    /** 调一次对话，可携带工具定义（tools 为空或 null 则不传）；toolChoice 为空时默认 auto，可传 "required" 或指定函数对象 */
    public ChatResult chatWithTools(AiModel cfg, List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                                    Object toolChoice, Integer maxTokens, Double temperature) {
        return chatWithTools(cfg, messages, tools, toolChoice, maxTokens, temperature, REQUEST_TIMEOUT, null);
    }

    private ChatResult chatWithTools(AiModel cfg, List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                                     Object toolChoice, Integer maxTokens, Double temperature, Duration timeout, Map<String, Object> extraBody) {
        String url = endpoint(cfg.getBaseUrl());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", cfg.getModel());
        body.put("messages", messages);
        body.put("stream", false);
        body.put("temperature", temperature != null ? temperature : (cfg.getTemperature() == null ? 0.3 : cfg.getTemperature()));
        body.put("max_tokens", maxTokens != null ? maxTokens : (cfg.getMaxTokens() == null ? 1024 : cfg.getMaxTokens()));
        Map<String, Object> thinkBody = extraBody != null ? extraBody : qwenNoThink(cfg);
        if (thinkBody != null) {
            body.putAll(thinkBody);
        }
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            body.put("tool_choice", toolChoice != null ? toolChoice : "auto");
        }

        String json;
        try {
            json = om.writeValueAsString(body);
        } catch (Exception e) {
            throw new BizException("构造模型请求失败");
        }

        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + cfg.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
        } catch (Exception e) {
            throw new BizException("接口地址不合法：" + cfg.getBaseUrl());
        }

        HttpResponse<String> resp;
        try {
            resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.net.http.HttpTimeoutException e) {
            throw new BizException("模型调用超时（" + timeout.toSeconds() + "s），请稍后重试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("模型调用被中断");
        } catch (Exception e) {
            log.warn("ai chat request failed: {}", e.toString());
            throw new BizException("模型调用失败：无法连接接口地址（请检查 baseUrl 与网络）");
        }

        JsonNode root = parse(resp.body());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new BizException("模型调用失败（HTTP " + resp.statusCode() + "）：" + extractError(root, resp.body()));
        }
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new BizException("模型返回格式异常：缺少 choices");
        }
        JsonNode ch = choices.get(0);
        JsonNode msg = ch.path("message");
        String content = msg.path("content").asText("");
        List<ToolCall> calls = new ArrayList<>();
        JsonNode tcs = msg.path("tool_calls");
        if (tcs.isArray()) {
            for (JsonNode tc : tcs) {
                String id = tc.path("id").asText("");
                JsonNode fn = tc.path("function");
                String name = fn.path("name").asText("");
                JsonNode argNode = fn.path("arguments");
                String arguments = argNode.isTextual() ? argNode.asText("") : argNode.toString();
                if (!name.isBlank()) {
                    calls.add(new ToolCall(id.isBlank() ? ("call_" + calls.size()) : id, name, arguments == null ? "{}" : arguments));
                }
            }
        }
        if (calls.isEmpty() && (content == null || content.isBlank())) {
            String fr = ch.path("finish_reason").asText("");
            throw new BizException("模型返回内容为空" + (fr.isEmpty() ? "" : "（finish_reason=" + fr + "）"));
        }
        JsonNode usage = root.path("usage");
        return new ChatResult(
                content == null ? "" : content.trim(),
                root.path("model").asText(cfg.getModel()),
                usage.path("prompt_tokens").asInt(0),
                usage.path("completion_tokens").asInt(0),
                calls);
    }

    /** 流式输出回调：每收到一段增量文本调用一次 */
    public interface StreamListener {
        void onDelta(String content);
    }

    private static final class ToolCallBuilder {
        String id;
        String name;
        final StringBuilder args = new StringBuilder();
    }

    /**
     * 流式对话（OpenAI 兼容 stream=true，SSE 逐行解析 delta）。
     * 文本增量实时回调 listener；工具调用增量在流结束后合并为完整 ToolCall 返回。
     * 兼容供应商不支持 stream_options 的情况（400 时自动去掉 include_usage 重试一次）。
     */
    public ChatResult chatStream(AiModel cfg, List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                                 Object toolChoice, Integer maxTokens, Double temperature, StreamListener listener) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", cfg.getModel());
        body.put("messages", messages);
        body.put("stream", true);
        body.put("stream_options", Map.of("include_usage", true));
        body.put("temperature", temperature != null ? temperature : (cfg.getTemperature() == null ? 0.3 : cfg.getTemperature()));
        body.put("max_tokens", maxTokens != null ? maxTokens : (cfg.getMaxTokens() == null ? 1024 : cfg.getMaxTokens()));
        Map<String, Object> thinkBody = qwenNoThink(cfg);
        if (thinkBody != null) {
            body.putAll(thinkBody);
        }
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            body.put("tool_choice", toolChoice != null ? toolChoice : "auto");
        }
        HttpResponse<InputStream> resp = sendStream(cfg, body);
        if (resp.statusCode() == 400) {
            String errBody = readQuietly(resp.body());
            if (errBody.contains("stream_options")) {
                body.remove("stream_options");
                resp = sendStream(cfg, body);
            } else {
                throw new BizException("模型调用失败（HTTP 400）：" + extractError(parse(errBody), errBody));
            }
        }
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            String errBody = readQuietly(resp.body());
            throw new BizException("模型调用失败（HTTP " + resp.statusCode() + "）：" + extractError(parse(errBody), errBody));
        }

        StringBuilder content = new StringBuilder();
        Map<Integer, ToolCallBuilder> builders = new TreeMap<>();
        String model = cfg.getModel();
        int promptTokens = 0;
        int completionTokens = 0;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith(":") || !line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if ("[DONE]".equals(data)) {
                    break;
                }
                JsonNode chunk = parse(data);
                if (chunk.hasNonNull("error")) {
                    throw new BizException("模型调用失败：" + extractError(chunk, data));
                }
                if (chunk.hasNonNull("model")) {
                    String m = chunk.get("model").asText("");
                    if (!m.isBlank()) {
                        model = m;
                    }
                }
                JsonNode usage = chunk.path("usage");
                if (usage.isObject()) {
                    promptTokens = usage.path("prompt_tokens").asInt(promptTokens);
                    completionTokens = usage.path("completion_tokens").asInt(completionTokens);
                }
                JsonNode choices = chunk.path("choices");
                if (!choices.isArray() || choices.isEmpty()) {
                    continue;
                }
                JsonNode delta = choices.get(0).path("delta");
                JsonNode cNode = delta.path("content");
                if (cNode.isTextual()) {
                    String t = cNode.asText("");
                    if (!t.isEmpty()) {
                        content.append(t);
                        if (listener != null) {
                            listener.onDelta(t);
                        }
                    }
                }
                JsonNode tcs = delta.path("tool_calls");
                if (tcs.isArray()) {
                    for (JsonNode tc : tcs) {
                        int idx = tc.path("index").asInt(0);
                        ToolCallBuilder b = builders.computeIfAbsent(idx, k -> new ToolCallBuilder());
                        if (tc.hasNonNull("id")) {
                            b.id = tc.get("id").asText();
                        }
                        JsonNode fn = tc.path("function");
                        if (fn.hasNonNull("name")) {
                            String n = fn.get("name").asText("");
                            if (!n.isEmpty()) {
                                b.name = b.name == null ? n : b.name + n;
                            }
                        }
                        if (fn.hasNonNull("arguments")) {
                            b.args.append(fn.get("arguments").asText(""));
                        }
                    }
                }
            }
        } catch (BizException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new BizException("模型调用超时，请稍后重试");
        } catch (Exception e) {
            log.warn("ai stream read failed: {}", e.toString());
            throw new BizException("模型流式读取失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }

        List<ToolCall> calls = new ArrayList<>();
        for (ToolCallBuilder b : builders.values()) {
            if (b.name == null || b.name.isBlank()) {
                continue;
            }
            String args = b.args.length() == 0 ? "{}" : b.args.toString();
            calls.add(new ToolCall(b.id == null || b.id.isBlank() ? ("call_" + calls.size()) : b.id, b.name, args));
        }
        String text = content.toString().trim();
        if (calls.isEmpty() && text.isEmpty()) {
            throw new BizException("模型返回内容为空");
        }
        return new ChatResult(text, model, promptTokens, completionTokens, calls);
    }

    private HttpResponse<InputStream> sendStream(AiModel cfg, Map<String, Object> body) {
        String json;
        try {
            json = om.writeValueAsString(body);
        } catch (Exception e) {
            throw new BizException("构造模型请求失败");
        }
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(endpoint(cfg.getBaseUrl())))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer " + cfg.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
        } catch (Exception e) {
            throw new BizException("接口地址不合法：" + cfg.getBaseUrl());
        }
        try {
            return http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        } catch (java.net.http.HttpTimeoutException e) {
            throw new BizException("模型调用超时，请稍后重试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("模型调用被中断");
        } catch (Exception e) {
            log.warn("ai stream request failed: {}", e.toString());
            throw new BizException("模型调用失败：无法连接接口地址（请检查 baseUrl 与网络）");
        }
    }

    private static String readQuietly(InputStream in) {
        try (InputStream s = in) {
            return new String(s.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Qwen3 系列推理模型默认开启思考（reasoning_content 会占用 max_tokens 预算）。
     * 平台所有对话场景最终只读取 content，开启思考会导致耗时骤增（~50s）甚至预算被思考耗尽、content 为空（finish_reason=length）。
     * 因此模型名含 qwen 时默认关闭思考，其它供应商请求体保持不变。
     */
    private Map<String, Object> qwenNoThink(AiModel cfg) {
        String model = cfg == null ? null : cfg.getModel();
        if (model != null && model.toLowerCase(Locale.ROOT).contains("qwen")) {
            return Map.of("chat_template_kwargs", Map.of("enable_thinking", false));
        }
        return null;
    }

    /** 测试连接用：发一条极短消息，验证地址 / Key / 模型名是否可用（推理模型会先输出思考，给 64 tokens 留余量） */
    public ChatResult ping(AiModel cfg) {
        List<Map<String, String>> msgs = List.of(Map.of("role", "user", "content", "ping"));
        return chat(cfg, msgs, 64, 0.0);
    }

    private List<Map<String, Object>> copyMessages(List<Map<String, String>> messages) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (messages != null) {
            for (Map<String, String> m : messages) {
                out.add(new LinkedHashMap<>(m));
            }
        }
        return out;
    }

    private JsonNode parse(String body) {
        try {
            return om.readTree(body == null ? "" : body);
        } catch (Exception e) {
            return om.createObjectNode();
        }
    }

    private String extractError(JsonNode root, String raw) {
        String msg = root.path("error").path("message").asText("");
        if (msg.isBlank()) {
            msg = root.path("message").asText("");
        }
        if (msg.isBlank()) {
            msg = raw == null ? "" : raw.replaceAll("\\s+", " ");
        }
        if (msg.length() > 200) {
            msg = msg.substring(0, 200) + "…";
        }
        return msg.isBlank() ? "未知错误" : msg;
    }

    /** baseUrl → chat/completions 完整地址 */
    public static String endpoint(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith("/chat/completions")) {
            return b;
        }
        return b + "/chat/completions";
    }

    public static List<Map<String, String>> messages(String system, String user) {
        List<Map<String, String>> list = new ArrayList<>();
        if (system != null && !system.isBlank()) {
            list.add(Map.of("role", "system", "content", system));
        }
        list.add(Map.of("role", "user", "content", user == null ? "" : user));
        return list;
    }
}
