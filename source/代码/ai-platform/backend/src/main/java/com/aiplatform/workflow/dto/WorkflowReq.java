package com.aiplatform.workflow.dto;

import lombok.Data;

/** 新建 / 编辑工作流请求 */
@Data
public class WorkflowReq {
    private Long orgId;
    /** 编码（新建时可选，留空自动生成；创建后不可修改） */
    private String code;
    private String name;
    private String description;
    /** DAG 图 JSON */
    private String graphJson;
}
