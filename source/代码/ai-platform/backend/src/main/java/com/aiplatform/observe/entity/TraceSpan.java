package com.aiplatform.observe.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 一次请求中的阶段 span（检索 / 本体 / 模型 / 工具 / 工作流节点） */
@Data
public class TraceSpan {
    private Long id;
    private String traceId;
    private String spanId;
    private String parentSpan;
    /** ROOT / KB_SEARCH / ONT_RETRIEVE / LLM / TOOL / WORKFLOW_NODE */
    private String kind;
    private String name;
    /** OK / ERROR / SKIPPED */
    private String status;
    private Integer startMs;
    private Integer durationMs;
    private String detailJson;
    private String errorMsg;
    private LocalDateTime createdAt;
}
