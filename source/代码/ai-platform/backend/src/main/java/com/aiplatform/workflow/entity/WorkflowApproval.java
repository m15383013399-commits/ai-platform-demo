package com.aiplatform.workflow.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 工作流人工审批任务 */
@Data
public class WorkflowApproval {
    private Long id;
    private Long runId;
    private Long workflowId;
    private String nodeId;
    private String nodeLabel;
    /** 审批角色 code：ADMIN / ORG_ADMIN / MODELER */
    private String roleCode;
    /** PENDING / APPROVED / REJECTED / CANCELED */
    private String status;
    private String comment;
    private Long approverId;
    private String approverName;
    private LocalDateTime decidedAt;
    private LocalDateTime createdAt;
    /** 非数据库字段：待办展示用的运行上下文 */
    private String workflowName;
    private String submitterName;
    private String question;
}
