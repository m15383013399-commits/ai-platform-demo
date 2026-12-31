package com.aiplatform.knowledge.dto;

import lombok.Data;

import java.util.List;

/** RAG 问答返回：答案 + 引用到的检索片段 + 所用模型与 token 统计 */
@Data
public class QaVO {
    private String answer;
    private String model;
    private String modelName;
    private Integer promptTokens;
    private Integer completionTokens;
    private List<SearchHitVO> references;
    /** 检索模式：hybrid（BM25+向量）/ bm25 */
    private String searchMode;
    private String vectorModel;
    private String vectorNote;
    /** 检索是否经过重排（Rerank） */
    private Boolean rerank;
    private String rerankModel;
    private String rerankNote;
    /** 检索是否经过查询改写 */
    private Boolean rewrite;
    private String rewriteModel;
    private String rewriteNote;
    private List<String> rewrittenQueries;
    /** 本轮追踪 id（运行追踪详情） */
    private String traceId;
    /** 引用编号校验结果（回答里的 [n] 是否与 references 一一对应） */
    private CitationCheck citationCheck;
}
