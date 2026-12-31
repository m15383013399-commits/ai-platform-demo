package com.aiplatform.agent.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 智能体会话（按 智能体 + 用户 隔离） */
@Data
public class AgentConversation {
    private Long id;
    private Long agentId;
    private Long orgId;
    private Long userId;
    private String title;
    /** 长对话压缩摘要（较早消息），只向模型提供摘要 + 最近 N 轮 */
    private String summary;
    /** 生成摘要时已覆盖的消息数（用于判断是否需要重新摘要） */
    private Integer summaryMsgCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
