package com.aiplatform.workflow.dto;

import lombok.Data;

import java.util.Map;

/** 运行工作流请求（页面试运行 / 开放 API 共用）；question 为流程输入参数 */
@Data
public class WorkflowRunReq {
    private String question;
    /** 额外输入参数（可选），会并入开始节点输出，可通过 {{start.xxx}} 引用 */
    private Map<String, Object> inputs;
}
