package com.aiplatform.knowledge.dto;

import lombok.Data;

import java.util.List;

/** 知识库检索结果：模式（hybrid / bm25）+ 命中列表 + 降级说明 */
@Data
public class SearchResultVO {
    /** hybrid = BM25 + 向量融合；bm25 = 仅 BM25（未启用或向量服务不可用） */
    private String mode;
    private String vectorModel;
    private String vectorNote;
    /** 是否执行了重排（Rerank） */
    private Boolean rerank;
    /** 重排模型名（执行了重排时有值） */
    private String rerankModel;
    /** 重排降级说明（重排服务不可用回退融合排序时给出原因） */
    private String rerankNote;
    /** 是否执行了查询改写（对话模型生成额外检索词，与原问题多路召回合并且去重） */
    private Boolean rewrite;
    /** 查询改写使用的对话模型名（执行了改写时有值） */
    private String rewriteModel;
    /** 查询改写降级说明（未配置模型 / 超时 / 输出不可用时给出原因） */
    private String rewriteNote;
    /** 模型生成的改写查询（不含原问题） */
    private List<String> rewrittenQueries;
    /** 调试信息：生效参数 + 分阶段耗时/明细（仅 /api/knowledge/search 返回） */
    private SearchDebugVO debug;
    private List<SearchHitVO> hits;
}
