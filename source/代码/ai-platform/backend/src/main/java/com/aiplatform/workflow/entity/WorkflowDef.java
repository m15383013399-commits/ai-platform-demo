package com.aiplatform.workflow.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 工作流定义：DAG 图以 JSON 存 graph_json，状态 0草稿 / 1已发布 / 2已停用 */
@Data
public class WorkflowDef {
    private Long id;
    private Long orgId;
    /** 工作流编码（全局唯一，开放 API 路径用） */
    private String code;
    private String name;
    private String description;
    private String graphJson;
    /** 0草稿 1已发布 2已停用 */
    private Integer status;
    /** 开放 API 调用密钥（发布时生成，可重置） */
    private String apiKey;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
