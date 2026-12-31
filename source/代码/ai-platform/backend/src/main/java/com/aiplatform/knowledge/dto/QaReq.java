package com.aiplatform.knowledge.dto;

import lombok.Data;

/** RAG 问答入参：基于所选知识库做 BM25 召回，再交给对话模型作答；modelId 为空时使用默认模型 */
@Data
public class QaReq {
    private Long kbId;
    private String query;
    private Integer topK;
    /** 可选：指定使用的模型配置 id（须启用且有 Key），不传则用默认模型 */
    private Long modelId;
}
