package com.aiplatform.agent.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 智能体配置：提示词 + 知识库 + 本体域 + 模型 */
@Data
public class Agent {
    private Long id;
    private Long orgId;
    private String name;
    private String description;
    private String systemPrompt;
    /** 指定对话模型 id；NULL 使用默认模型 */
    private Long modelId;
    /** 绑定的知识库 id 数组 JSON 字符串，如 [5] */
    private String kbIds;
    /** 兼容字段：绑定本体域 id（取 domainIds 的第一个）；新逻辑请读 domainIds */
    private Long domainId;
    /** 绑定的本体域 id 数组 JSON 字符串，如 [1,2]（多域合并检索） */
    private String domainIds;
    /** 绑定的工具 id 数组 JSON 字符串，如 [1,2] */
    private String toolIds;
    /** 工具调用方式：AUTO 模型自动决定 / MANUAL 人工在输入区引用（默认 AUTO） */
    private String toolMode;
    /** 绑定的工作流 id（工作流型智能体：非空时对话按工作流 DAG 执行，忽略提示词/知识库/本体/工具配置） */
    private Long workflowId;
    private Integer topK;
    private Integer ontTopK;
    private Integer status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
