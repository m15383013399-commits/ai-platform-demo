package com.aiplatform.knowledge.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 重排配置：调用本地向量服务（embedding-service）的 /v1/rerank（bge-reranker-base 交叉编码精排）。
 * base-url 留空时复用 app.embedding.base-url（同一个 8090 容器）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.rerank")
public class RerankProperties {

    /** 是否启用重排（关掉后使用 BM25 + 向量融合排序） */
    private boolean enabled = true;

    /** 重排服务地址，留空则复用 app.embedding.base-url */
    private String baseUrl = "";

    private String model = "bge-reranker-base";

    /** 单次重排调用超时（秒） */
    private int timeoutSeconds = 12;

    /** 送入重排的候选切片数（融合排序后的前 N 条；20 条约 3s，默认 12 条约 2s） */
    private int candidates = 12;
}
