package com.aiplatform.mcp.service;

import com.aiplatform.common.BizException;
import com.aiplatform.tool.service.ToolHttpGuard;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * MCP 客户端（Streamable HTTP，JSON-RPC 2.0）：
 * 一次会话 = initialize → notifications/initialized → tools/list | tools/call。
 * 兼容：服务端返回 application/json 或 text/event-stream（SSE 事件流）；响应头 Mcp-Session-Id 自动回带。
 * 不支持的传输：stdio、旧版 HTTP+SSE（GET /sse 长连接）；请求前同样走 ToolHttpGuard（SSRF 防护）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class McpClient {

    public static final String PROTOCOL_VERSION = "2025-03-26";
    public static final String TRANSPORT_HTTP = "HTTP";

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final int MAX_BODY_BYTES = 4 * 1024 * 1024;
    private static final int MAX_TOOL_PAGES = 10;

    private final ObjectMapper om;
    private final ToolHttpGuard httpGuard;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public static class InitInfo {
        public String serverName;
        public String serverVersion;
        public String protocolVersion;
        public String instructions;
    }

    public static class ToolInfo {
        public String name;
        public String title;
        public String description;
        public JsonNode inputSchema;
    }

    public static class CallResult {
        public String text;
        public boolean isError;
    }

    /** 建立会话并完成 initialize 握手（失败抛 BizException，消息可直接展示） */
    public Session open(URI uri, Map<String, String> authHeaders) {
        Session s = new Session(uri, authHeaders == null ? Map.of() : authHeaders);
        s.handshake();
        return s;
    }

    /** 一次 MCP 会话（无底层长连接：每个 JSON-RPC 请求独立 POST，靠 Mcp-Session-Id 关联） */
    public class Session {

        private final URI uri;
        private final Map<String, String> authHeaders;
        private final AtomicInteger idGen = new AtomicInteger(0);
        private String sessionId;
        private String protocolVersion;
        private InitInfo init;

        Session(URI uri, Map<String, String> authHeaders) {
            this.uri = uri;
            this.authHeaders = authHeaders;
        }

        public InitInfo init() {
            return init;
        }

        void handshake() {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("protocolVersion", PROTOCOL_VERSION);
            params.put("capabilities", Map.of());
            Map<String, Object> clientInfo = new LinkedHashMap<>();
            clientInfo.put("name", "ai-platform");
            clientInfo.put("version", "0.1.0");
            params.put("clientInfo", clientInfo);
            JsonNode result = request("initialize", params);
            InitInfo info = new InitInfo();
            JsonNode si = result != null && result.has("serverInfo") ? result.get("serverInfo") : null;
            info.serverName = si != null && si.hasNonNull("name") ? si.get("name").asText() : null;
            info.serverVersion = si != null && si.hasNonNull("version") ? si.get("version").asText() : null;
            info.protocolVersion = result != null && result.hasNonNull("protocolVersion")
                    ? result.get("protocolVersion").asText() : null;
            info.instructions = result != null && result.hasNonNull("instructions")
                    ? result.get("instructions").asText() : null;
            this.init = info;
            if (StringUtils.hasText(info.protocolVersion)) {
                this.protocolVersion = info.protocolVersion;
            }
            // 通知无 id，按规范服务器返回 202 Accepted；个别实现可能返回 200 空体，失败不阻断（tools/list 会暴露真正问题）
            try {
                Map<String, Object> note = new LinkedHashMap<>();
                note.put("jsonrpc", "2.0");
                note.put("method", "notifications/initialized");
                post(note, false, null);
            } catch (Exception e) {
                log.debug("mcp initialized notification failed: {}", e.getMessage());
            }
        }

        public List<ToolInfo> listTools() {
            List<ToolInfo> out = new ArrayList<>();
            String cursor = null;
            for (int page = 0; page < MAX_TOOL_PAGES; page++) {
                Map<String, Object> params = new LinkedHashMap<>();
                if (StringUtils.hasText(cursor)) {
                    params.put("cursor", cursor);
                }
                JsonNode result = request("tools/list", params);
                JsonNode arr = result != null && result.has("tools") ? result.get("tools") : null;
                if (arr != null && arr.isArray()) {
                    for (JsonNode t : arr) {
                        if (t == null || !t.isObject() || !t.hasNonNull("name")) {
                            continue;
                        }
                        ToolInfo ti = new ToolInfo();
                        ti.name = t.get("name").asText();
                        if (t.hasNonNull("title")) {
                            ti.title = t.get("title").asText();
                        } else if (t.has("annotations") && t.get("annotations").hasNonNull("title")) {
                            ti.title = t.get("annotations").get("title").asText();
                        }
                        ti.description = t.hasNonNull("description") ? t.get("description").asText() : null;
                        ti.inputSchema = t.get("inputSchema");
                        out.add(ti);
                    }
                }
                cursor = result != null && result.hasNonNull("nextCursor") ? result.get("nextCursor").asText() : null;
                if (!StringUtils.hasText(cursor)) {
                    break;
                }
            }
            return out;
        }

        public CallResult callTool(String toolName, Map<String, Object> arguments) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("name", toolName);
            params.put("arguments", arguments == null ? Map.of() : arguments);
            JsonNode result = request("tools/call", params);
            CallResult r = new CallResult();
            r.text = extractContent(result);
            r.isError = result != null && result.hasNonNull("isError") && result.get("isError").asBoolean(false);
            return r;
        }

        private JsonNode request(String method, Map<String, Object> params) {
            int id = idGen.incrementAndGet();
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("jsonrpc", "2.0");
            req.put("id", id);
            req.put("method", method);
            if (params != null) {
                req.put("params", params);
            }
            JsonNode msg = post(req, true, (long) id);
            if (msg == null) {
                throw new BizException("MCP 服务无响应（" + method + "）");
            }
            if (msg.has("error") && !msg.get("error").isNull()) {
                JsonNode e = msg.get("error");
                String m = e.hasNonNull("message") ? e.get("message").asText() : e.toString();
                String code = e.hasNonNull("code") ? "（code " + e.get("code").asInt() + "）" : "";
                throw new BizException("MCP 错误：" + m + code);
            }
            return msg.get("result");
        }

        private JsonNode post(Map<String, Object> payload, boolean expectReply, Long replyId) {
            httpGuard.checkBeforeRequest(uri);
            String body;
            try {
                body = om.writeValueAsString(payload);
            } catch (Exception e) {
                throw new BizException("MCP 请求序列化失败");
            }
            HttpRequest.Builder b = HttpRequest.newBuilder(uri)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            if (StringUtils.hasText(sessionId)) {
                b.header("Mcp-Session-Id", sessionId);
            }
            if (StringUtils.hasText(protocolVersion)) {
                b.header("MCP-Protocol-Version", protocolVersion);
            }
            authHeaders.forEach(b::setHeader);
            HttpResponse<byte[]> resp;
            try {
                CompletableFuture<HttpResponse<byte[]>> fut = http.sendAsync(b.build(), HttpResponse.BodyHandlers.ofByteArray());
                try {
                    resp = fut.get(REQUEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
                } catch (TimeoutException te) {
                    fut.cancel(true);
                    throw new BizException("MCP 服务响应超时（" + REQUEST_TIMEOUT.toSeconds() + "s）");
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new BizException("MCP 调用被中断");
            } catch (ExecutionException ee) {
                Throwable cause = ee.getCause() == null ? ee : ee.getCause();
                if (cause instanceof java.net.http.HttpTimeoutException) {
                    throw new BizException("MCP 服务响应超时（" + REQUEST_TIMEOUT.toSeconds() + "s）");
                }
                if (cause instanceof ConnectException) {
                    throw new BizException("无法连接 MCP 服务（" + uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "") + "）");
                }
                if (cause instanceof UnknownHostException) {
                    throw new BizException("无法解析 MCP 服务主机：" + uri.getHost());
                }
                String m = cause.getMessage();
                throw new BizException("MCP 服务调用失败："
                        + (StringUtils.hasText(m) ? m : cause.getClass().getSimpleName()));
            }

            resp.headers().firstValue("Mcp-Session-Id").ifPresent(v -> {
                if (StringUtils.hasText(v)) {
                    this.sessionId = v.trim();
                }
            });
            int code = resp.statusCode();
            if (!expectReply) {
                if (code < 200 || code >= 300) {
                    log.debug("mcp notification status {}", code);
                }
                return null;
            }
            byte[] bytes = resp.body() == null ? new byte[0] : resp.body();
            if (bytes.length > MAX_BODY_BYTES) {
                throw new BizException("MCP 响应过大（超过 " + (MAX_BODY_BYTES / 1024 / 1024) + "MB）");
            }
            String text = new String(bytes, StandardCharsets.UTF_8).trim();
            if (code == 401 || code == 403) {
                throw new BizException("MCP 服务认证失败（HTTP " + code + "），请检查认证方式与令牌 / 请求头");
            }
            if (code == 404) {
                throw new BizException("MCP 端点不存在（HTTP 404），请确认地址是 Streamable HTTP 端点（通常以 /mcp 结尾）");
            }
            if (code == 405) {
                throw new BizException("MCP 服务返回 HTTP 405，请确认地址是 Streamable HTTP 端点并支持 POST");
            }
            if (code < 200 || code >= 300) {
                throw new BizException("MCP 服务返回 HTTP " + code
                        + (text.isEmpty() ? "" : "：" + limit(text.replaceAll("\\s+", " "), 200)));
            }
            String contentType = resp.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
            JsonNode msg = contentType.contains("text/event-stream") ? pickFromSse(text, replyId) : pickFromJson(text, replyId);
            if (msg == null) {
                throw new BizException("MCP 服务返回内容无法解析（" + limit(text.replaceAll("\\s+", " "), 120) + "）");
            }
            return msg;
        }

        private String extractContent(JsonNode result) {
            if (result == null || result.isNull()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            JsonNode arr = result.get("content");
            if (arr != null && arr.isArray()) {
                for (JsonNode c : arr) {
                    if (c == null || !c.isObject()) {
                        continue;
                    }
                    String type = c.hasNonNull("type") ? c.get("type").asText() : "";
                    String part;
                    switch (type) {
                        case "text" -> part = c.hasNonNull("text") ? c.get("text").asText() : "";
                        case "image" -> part = "[图片" + (c.hasNonNull("mimeType") ? " " + c.get("mimeType").asText() : "") + "]";
                        case "audio" -> part = "[音频" + (c.hasNonNull("mimeType") ? " " + c.get("mimeType").asText() : "") + "]";
                        case "resource" -> {
                            JsonNode res = c.get("resource");
                            if (res != null && res.hasNonNull("text")) {
                                part = res.get("text").asText();
                            } else {
                                part = "[资源" + (res != null && res.hasNonNull("uri") ? " " + res.get("uri").asText() : "") + "]";
                            }
                        }
                        case "resource_link" -> part = "[资源链接" + (c.hasNonNull("uri") ? " " + c.get("uri").asText() : "") + "]";
                        default -> part = "[" + type + "]";
                    }
                    if (!part.isEmpty()) {
                        if (sb.length() > 0) {
                            sb.append('\n');
                        }
                        sb.append(part);
                    }
                }
            }
            if (sb.length() == 0 && result.has("structuredContent") && !result.get("structuredContent").isNull()) {
                try {
                    return om.writeValueAsString(result.get("structuredContent"));
                } catch (Exception ignore) {
                    // 退回空文本
                }
            }
            return sb.toString();
        }
    }

    private JsonNode pickFromJson(String text, Long replyId) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        try {
            JsonNode n = om.readTree(text);
            if (n != null && n.isArray()) {
                for (JsonNode x : n) {
                    if (matchId(x, replyId)) {
                        return x;
                    }
                }
                return null;
            }
            if (n != null && (n.has("result") || n.has("error"))
                    && (replyId == null || !n.has("id") || matchId(n, replyId))) {
                return n;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private JsonNode pickFromSse(String text, Long replyId) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        StringBuilder data = new StringBuilder();
        for (String line : text.split("\r?\n")) {
            if (line.startsWith("data:")) {
                if (data.length() > 0) {
                    data.append('\n');
                }
                data.append(line.substring(5).trim());
            } else if (line.isEmpty()) {
                JsonNode m = trySseEvent(data.toString(), replyId);
                if (m != null) {
                    return m;
                }
                data.setLength(0);
            }
        }
        return trySseEvent(data.toString(), replyId);
    }

    private JsonNode trySseEvent(String json, Long replyId) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            JsonNode n = om.readTree(json);
            if (n == null) {
                return null;
            }
            if (n.isArray()) {
                for (JsonNode x : n) {
                    if (matchId(x, replyId)) {
                        return x;
                    }
                }
                return null;
            }
            if (replyId == null || matchId(n, replyId)) {
                if (n.has("result") || n.has("error")) {
                    return n;
                }
            }
        } catch (Exception ignore) {
            // 非 JSON 事件忽略
        }
        return null;
    }

    private boolean matchId(JsonNode n, Long replyId) {
        if (n == null || replyId == null || !n.has("id")) {
            return false;
        }
        return String.valueOf(replyId).equals(n.get("id").asText());
    }

    private String limit(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
