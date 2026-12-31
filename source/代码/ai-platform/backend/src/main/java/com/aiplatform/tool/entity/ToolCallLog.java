package com.aiplatform.tool.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 工具调用日志（智能体对话调用 / 页面测试调用） */
@Data
public class ToolCallLog {
    private Long id;
    private Long toolId;
    private String toolCode;
    private String toolName;
    private Long agentId;
    private Long conversationId;
    private String triggerSource;
    private Long userId;
    private String argsJson;
    private String resultText;
    private String status;
    private String errorMsg;
    private Integer durationMs;
    private LocalDateTime createdAt;
}
