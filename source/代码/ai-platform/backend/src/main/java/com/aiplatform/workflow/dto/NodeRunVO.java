package com.aiplatform.workflow.dto;

import lombok.Data;

import java.util.List;

/** 工作流单个节点的执行明细 */
@Data
public class NodeRunVO {
    private String nodeId;
    private String type;
    private String label;
    /** SUCCESS / ERROR / SKIPPED / WAITING */
    private String status;
    private String summary;
    /** 节点输出文本摘要（过长截断） */
    private String outputText;
    private String error;
    private Integer durationMs;
    /** 实际执行次数（含重试；跳过节点为空） */
    private Integer attempts;
    /** 容器节点（循环/并行）的子执行明细：循环每轮 / 并行每分支各一条，内部为子流程节点明细 */
    private List<NodeRunVO> children;
    /** 循环实际执行轮数（其它节点为空） */
    private Integer iterations;
}
