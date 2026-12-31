package com.aiplatform.workflow.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 工作流返回（含 DAG 图与开放 API 密钥，仅对可见用户返回） */
@Data
public class WorkflowVO {
    private Long id;
    private Long orgId;
    private String orgName;
    private String code;
    private String name;
    private String description;
    private String graphJson;
    /** 0草稿 1已发布 2已停用 */
    private Integer status;
    private String apiKey;
    private Long createdBy;
    private String createdByName;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
