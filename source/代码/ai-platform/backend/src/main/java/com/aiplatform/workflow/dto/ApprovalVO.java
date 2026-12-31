package com.aiplatform.workflow.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 审批任务 VO（待办 / 记录） */
@Data
public class ApprovalVO {
    private Long id;
    private Long runId;
    private Long workflowId;
    private String workflowName;
    private String nodeId;
    private String nodeLabel;
    private String roleCode;
    private String status;
    private String comment;
    private Long approverId;
    private String approverName;
    private String submitterName;
    /** 发起时的输入问题 */
    private String question;
    private LocalDateTime decidedAt;
    private LocalDateTime createdAt;
}
