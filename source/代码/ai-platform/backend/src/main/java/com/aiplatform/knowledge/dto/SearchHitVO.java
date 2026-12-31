package com.aiplatform.knowledge.dto;

import lombok.Data;

@Data
public class SearchHitVO {
    private Long chunkId;
    private Long docId;
    private String docName;
    private Integer seq;
    private String section;
    private String chunkType;
    private String content;
    /** 最终得分：启用重排时为 rerank 相关度（0~1）；否则为混合检索 0~1 融合分（0.55*BM25归一化 + 0.45*向量余弦）或 BM25 原始分 */
    private Double score;
    /** 重排前的排序分（融合分 / BM25 原始分；仅执行了重排时有值） */
    private Double fusedScore;
    /** 重排相关度（0~1，交叉编码 sigmoid；仅执行了重排时有值） */
    private Double rerankScore;
    /** BM25 原始分（未命中 BM25 候选时为 null） */
    private Double bm25Score;
    /** 向量余弦相似度（未命中向量候选或向量不可用时为 null） */
    private Double vectorScore;
    /** 命中来源：BM25 / VECTOR / BOTH */
    private String matchType;
}
