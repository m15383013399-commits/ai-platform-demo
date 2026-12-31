package com.aiplatform.knowledge.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 混合检索默认参数：权重与候选池大小。
 * 检索测试页「调试面板」可对单次请求覆盖这些值（不修改全局配置）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.search")
public class SearchProperties {

    /** BM25 归一化分权重（与 vector-weight 按和归一化后使用） */
    private double bm25Weight = 0.55;

    /** 向量余弦相似度权重（与 bm25-weight 按和归一化后使用） */
    private double vectorWeight = 0.45;

    /** 召回候选上限（BM25 与向量各取 min(topK*2, 本值)，送重排的候选也受此限制） */
    private int candidateLimit = 40;
}
