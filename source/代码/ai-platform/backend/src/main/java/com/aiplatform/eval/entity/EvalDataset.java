package com.aiplatform.eval.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 评测集：一组用例 + 固定执行目标（知识库或智能体） */
@Data
public class EvalDataset {
    private Long id;
    private String name;
    /** QA 知识库问答 / AGENT 智能体对话 */
    private String scene;
    private Long kbId;
    private Long agentId;
    private Integer topK;
    private String description;
    private Integer status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
