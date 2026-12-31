package com.aiplatform.observe.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 一次请求的完整追踪（含阶段 span 列表，由服务层填充） */
@Data
public class TraceRun {
    private Long id;
    private String traceId;
    private String scene;
    private Long refId;
    private String refName;
    private String question;
    private String answerPreview;
    private String status;
    private String errorMsg;
    private Integer durationMs;
    private Integer promptTokens;
    private Integer completionTokens;
    private Integer spanCount;
    private Long userId;
    private String username;
    private LocalDateTime createdAt;
    /** 非数据库字段：详情时加载 */
    private java.util.List<TraceSpan> spans;
}
