package com.aiplatform.workflow.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 工作流运行结果 / 运行记录 */
@Data
public class WorkflowRunVO {
    private Long id;
    private Long workflowId;
    private String workflowName;
    /** PAGE / API */
    private String source;
    private String question;
    private String inputJson;
    private String outputText;
    /** SUCCESS / ERROR / WAITING / REJECTED */
    private String status;
    /** 等待审批时所在的节点 id */
    private String currentNode;
    private String errorMsg;
    private List<NodeRunVO> nodeRuns;
    private Integer durationMs;
    private Integer promptTokens;
    private Integer completionTokens;
    private Long userId;
    private LocalDateTime createdAt;
}
