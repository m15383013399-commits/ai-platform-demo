package com.aiplatform.agent.dto;

import lombok.Data;

import java.util.List;

/** 智能体新建 / 编辑入参 */
@Data
public class AgentReq {
    private Long orgId;
    private String name;
    private String description;
    private String systemPrompt;
    /** 指定模型 id；null 使用默认模型 */
    private Long modelId;
    /** 绑定的知识库 id 列表 */
    private List<Long> kbIds;
    /** 绑定的本体域 id 列表（可多选，合并检索）；不传 domainIds 时兼容旧的 domainId 单值 */
    private List<Long> domainIds;
    /** 兼容字段：单个本体域 id（仅当 domainIds 未传时生效） */
    private Long domainId;
    /** 绑定的工具 id 列表 */
    private List<Long> toolIds;
    /** 工具调用方式：AUTO 自动（默认）/ MANUAL 人工引用 */
    private String toolMode;
    /** 绑定的工作流 id（可选）：非空即「工作流型智能体」，对话按工作流执行 */
    private Long workflowId;
    private Integer topK;
    private Integer ontTopK;
    private Integer status;
}
