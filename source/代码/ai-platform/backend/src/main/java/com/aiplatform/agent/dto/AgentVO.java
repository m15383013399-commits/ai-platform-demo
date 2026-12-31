package com.aiplatform.agent.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 智能体列表 / 详情返回 */
@Data
public class AgentVO {
    private Long id;
    private Long orgId;
    private String orgName;
    private String name;
    private String description;
    private String systemPrompt;
    private Long modelId;
    private String modelName;
    private List<Long> kbIds;
    private List<String> kbNames;
    /** 兼容字段：首个绑定本体域 id（等于 domainIds[0]） */
    private Long domainId;
    private String domainName;
    /** 绑定的本体域 id 列表（多域合并检索） */
    private List<Long> domainIds;
    private List<String> domainNames;
    private List<Long> toolIds;
    private List<String> toolNames;
    /** 工具调用方式：AUTO / MANUAL */
    private String toolMode;
    /** 绑定的工作流 id（非空为工作流型智能体） */
    private Long workflowId;
    private String workflowName;
    private Integer topK;
    private Integer ontTopK;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
