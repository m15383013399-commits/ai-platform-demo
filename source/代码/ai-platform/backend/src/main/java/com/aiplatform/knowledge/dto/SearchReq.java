package com.aiplatform.knowledge.dto;

import lombok.Data;

/** 知识库检索请求。调试参数（权重/候选/开关）只对本次请求生效，不修改全局配置。 */
@Data
public class SearchReq {
    private Long kbId;
    private String query;
    private Integer topK;
    /** BM25 权重（与 vectorWeight 按和归一化），留空用 app.search.bm25-weight */
    private Double bm25Weight;
    /** 向量权重（与 bm25Weight 按和归一化），留空用 app.search.vector-weight */
    private Double vectorWeight;
    /** 召回候选上限 5~40，留空用 app.search.candidate-limit */
    private Integer candidates;
    /** 是否使用向量召回，留空用 app.embedding.enabled */
    private Boolean vector;
    /** 是否执行查询改写，留空用 app.query-rewrite.enabled */
    private Boolean rewrite;
    /** 是否执行重排，留空用 app.rerank.enabled */
    private Boolean rerank;
}
