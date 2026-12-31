package com.aiplatform.agent.dto;

import com.aiplatform.knowledge.dto.SearchHitVO;
import com.aiplatform.tool.dto.ToolCallFact;
import lombok.Data;

import java.util.List;

/** 智能体对话返回：答案 + 知识库引用 + 本体依据 + 模型统计 */
@Data
public class ChatVO {
    private Long conversationId;
    private String answer;
    private String model;
    private String modelName;
    private Integer promptTokens;
    private Integer completionTokens;
    private Long domainId;
    private String domainName;
    private List<SearchHitVO> kbHits;
    private List<OntInstanceFact> ontInstances;
    private List<OntEdgeFact> ontEdges;
    /** 本轮工具调用记录 */
    private List<ToolCallFact> toolCalls;
    /** 本轮追踪 id（运行追踪详情） */
    private String traceId;
}
