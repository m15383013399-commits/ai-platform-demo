package com.aiplatform.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** SSE 事件发送小工具：统一按 `event: <name>` + JSON data 输出，客户端断开时静默忽略 */
@Slf4j
public final class SseEvents {

    private SseEvents() {
    }

    /**
     * 发送一个 SSE 事件。
     * @return 发送成功返回 true；客户端已断开或序列化失败返回 false
     */
    public static boolean send(SseEmitter emitter, ObjectMapper om, String event, Object data) {
        if (emitter == null) {
            return false;
        }
        try {
            String json = om.writeValueAsString(data == null ? "" : data);
            emitter.send(SseEmitter.event().name(event).data(json, MediaType.TEXT_PLAIN));
            return true;
        } catch (Exception e) {
            // 客户端断开（broken pipe / async request completed）属正常情况
            log.debug("sse send skipped (event={}): {}", event, e.getMessage());
            return false;
        }
    }

    /** 发送 `event: error` 后正常结束流 */
    public static void fail(SseEmitter emitter, ObjectMapper om, String message) {
        try {
            if (send(emitter, om, "error", java.util.Map.of("msg", message == null ? "生成失败" : message))) {
                emitter.complete();
            }
        } catch (Exception ignored) {
        }
    }
}
