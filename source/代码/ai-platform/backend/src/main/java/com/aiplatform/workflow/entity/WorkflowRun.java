package com.aiplatform.workflow.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 工作流一次运行记录（页面试运行 / 开放 API 调用） */
@Data
public class WorkflowRun {
    private Long id;
    private Long workflowId;
    private String workflowName;
    private Long userId;
    /** 运行发起人 user_id（审批待办展示用） */
    private Long submitterId;
    private Long orgId;
    /** PAGE / API / AGENT */
    private String source;
    private String inputJson;
    private String outputText;
    /** SUCCESS / ERROR / WAITING（等待审批）/ REJECTED（审批驳回） */
    private String status;
    private String errorMsg;
    private String nodeRunsJson;
    /** 审批暂停时的执行上下文快照（ExecState + 进度） */
    private String resumeJson;
    /** 暂停所在的审批节点 id */
    private String currentNode;
    private Integer durationMs;
    private Integer promptTokens;
    private Integer completionTokens;
    private LocalDateTime createdAt;
}
