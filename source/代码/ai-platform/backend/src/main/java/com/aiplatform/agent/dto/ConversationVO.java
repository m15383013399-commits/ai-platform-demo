package com.aiplatform.agent.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 历史会话列表项 */
@Data
public class ConversationVO {
    private Long id;
    private Long agentId;
    private String title;
    /** 长对话压缩摘要（仅超过阈值后生成） */
    private String summary;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
