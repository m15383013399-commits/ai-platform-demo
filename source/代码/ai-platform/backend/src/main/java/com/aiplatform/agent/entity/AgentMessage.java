package com.aiplatform.agent.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 智能体会话消息：assistant 消息落引用片段与本体依据快照，便于历史回看 */
@Data
public class AgentMessage {
    private Long id;
    private Long conversationId;
    private String role;
    private String content;
    private String refsJson;
    private String factsJson;
    private String toolCallsJson;
    /** 用户消息人工引用的工具 id 数组 JSON（仅 user 消息使用） */
    private String refToolIds;
    private String model;
    private String modelName;
    private Integer promptTokens;
    private Integer completionTokens;
    private LocalDateTime createdAt;
}
