package com.aiplatform.knowledge.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 向量召回配置：任意 OpenAI 兼容 /embeddings 接口（默认本地 Ollama + bge-m3，免费、内网部署）。
 * baseUrl 示例：http://localhost:11434（自动拼 /v1/embeddings）或 https://xxx/v1。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.embedding")
public class EmbeddingProperties {

    /** 是否启用向量召回（关掉后只走 BM25） */
    private boolean enabled = true;

    private String baseUrl = "http://localhost:11434";

    private String model = "bge-m3";

    private String apiKey = "";

    /** 单次 HTTP 调用超时（秒） */
    private int timeoutSeconds = 30;

    /** 批量 embedding 时每次最多送多少条切片 */
    private int batchSize = 16;

    /** 向量相似度低于该值的切片不参与融合（0~1，仅作为兜底过滤） */
    private double minScore = 0.0;
}
