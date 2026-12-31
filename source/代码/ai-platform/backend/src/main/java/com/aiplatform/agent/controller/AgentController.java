package com.aiplatform.agent.controller;

import com.aiplatform.agent.dto.*;
import com.aiplatform.agent.service.AgentChatService;
import com.aiplatform.agent.service.AgentService;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.RequirePerm;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.common.BizException;
import com.aiplatform.common.SseEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * M2 智能体：配置管理 + 对话（知识库 + 本体）+ 会话历史。
 * 读接口 agent:view；写接口（新建/编辑/删除智能体）agent:edit。
 */
@Slf4j
@RestController
@RequestMapping("/api/agents")
@RequiredArgsConstructor
@RequirePerm("agent:view")
public class AgentController {

    private final AgentService agentService;
    private final AgentChatService chatService;
    private final ThreadPoolTaskExecutor streamExecutor;
    private final ObjectMapper om;

    @GetMapping
    public ApiResponse<List<AgentVO>> list() {
        return ApiResponse.ok(agentService.listAgents());
    }

    /** 配置页下拉：可用模型 / 可见知识库 / 本体域 */
    @GetMapping("/options")
    public ApiResponse<Map<String, Object>> options() {
        return ApiResponse.ok(agentService.options());
    }

    @RequirePerm("agent:edit")
    @PostMapping
    public ApiResponse<AgentVO> create(@RequestBody AgentReq req) {
        return ApiResponse.ok(agentService.create(req));
    }

    @RequirePerm("agent:edit")
    @PutMapping("/{id}")
    public ApiResponse<AgentVO> update(@PathVariable Long id, @RequestBody AgentReq req) {
        return ApiResponse.ok(agentService.update(id, req));
    }

    @RequirePerm("agent:edit")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        agentService.delete(id);
        return ApiResponse.ok();
    }

    // ---------- 对话 / 会话 ----------

    @PostMapping("/chat")
    public ApiResponse<ChatVO> chat(@RequestBody ChatReq req) {
        return ApiResponse.ok(chatService.chat(req));
    }

    /**
     * 流式对话（SSE）：事件依次为 meta（conversationId）→ status（阶段提示，可多次）→ delta（文本增量，可多次）→ done（完整 ChatVO）；
     * 出错时发送 error（{msg}）。认证头仍走 Authorization: Bearer。
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@RequestBody ChatReq req) {
        LoginUser cur = UserContext.require();
        SseEmitter emitter = new SseEmitter(180_000L);
        streamExecutor.execute(() -> {
            UserContext.set(cur);
            try {
                AgentChatService.ChatStreamSink sink = new AgentChatService.ChatStreamSink() {
                    @Override
                    public void meta(Long conversationId) {
                        SseEvents.send(emitter, om, "meta", Map.of("conversationId", conversationId));
                    }

                    @Override
                    public void status(String text) {
                        SseEvents.send(emitter, om, "status", Map.of("text", text == null ? "" : text));
                    }

                    @Override
                    public void delta(String text) {
                        SseEvents.send(emitter, om, "delta", Map.of("content", text == null ? "" : text));
                    }
                };
                ChatVO vo = chatService.chatStream(req, sink);
                if (SseEvents.send(emitter, om, "done", vo)) {
                    emitter.complete();
                }
            } catch (BizException e) {
                SseEvents.fail(emitter, om, e.getMessage());
            } catch (Exception e) {
                log.error("agent chat stream failed", e);
                SseEvents.fail(emitter, om, "服务器异常：" + e.getMessage());
            } finally {
                UserContext.clear();
            }
        });
        return emitter;
    }

    @GetMapping("/{agentId}/conversations")
    public ApiResponse<List<ConversationVO>> conversations(@PathVariable Long agentId) {
        return ApiResponse.ok(agentService.listConversations(agentId));
    }

    @GetMapping("/conversations/{conversationId}/messages")
    public ApiResponse<List<AgentMessageVO>> messages(@PathVariable Long conversationId) {
        return ApiResponse.ok(agentService.listMessages(conversationId));
    }

    /** 删除自己的会话（有 agent:view 即可，无需编辑权限） */
    @DeleteMapping("/conversations/{conversationId}")
    public ApiResponse<Void> deleteConversation(@PathVariable Long conversationId) {
        agentService.deleteConversation(conversationId);
        return ApiResponse.ok();
    }
}
