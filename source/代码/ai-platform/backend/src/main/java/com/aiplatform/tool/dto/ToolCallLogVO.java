package com.aiplatform.tool.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 工具调用日志返回 */
@Data
public class ToolCallLogVO {
    private Long id;
    private Long toolId;
    private String toolCode;
    private String toolName;
    private Long agentId;
    private String agentName;
    private Long conversationId;
    private String triggerSource;
    private Long userId;
    private String userName;
    private String argsJson;
    private String resultText;
    private String status;
    private String errorMsg;
    private Integer durationMs;
    private LocalDateTime createdAt;
}
