package com.aiplatform.agent.dto;

import com.aiplatform.knowledge.dto.SearchHitVO;
import com.aiplatform.tool.dto.ToolCallFact;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 会话历史消息（含当时的知识库引用与本体依据快照） */
@Data
public class AgentMessageVO {
    private Long id;
    private String role;
    private String content;
    private List<SearchHitVO> kbHits;
    private Long domainId;
    private String domainName;
    private List<OntInstanceFact> ontInstances;
    private List<OntEdgeFact> ontEdges;
    private List<ToolCallFact> toolCalls;
    /** 人工引用的工具（仅 user 消息） */
    private List<Long> toolRefIds;
    private List<String> toolRefNames;
    private String model;
    private String modelName;
    private Integer promptTokens;
    private Integer completionTokens;
    private LocalDateTime createdAt;
}
