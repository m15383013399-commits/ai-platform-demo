package com.aiplatform.knowledge.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 外部模型默认配置（可选）。
 * 运行期的对话模型改由页面「系统管理 → 模型配置」维护并落库（ai_model 表）；
 * 这里的值仅在 ai_model 表为空且提供了 api-key 时用于首次种子数据，
 * 以及给 embedding 等后续能力预留。DeepSeek 只有 chat 接口，embedding 需另选服务。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {

    private String apiKey;
    private String baseUrl;
    private String chatModel;
    private String embeddingModel;

    /** 拿到 API 且配置了 embedding 模型后才返回 true */
    public boolean embeddingEnabled() {
        return apiKey != null && !apiKey.isBlank()
                && embeddingModel != null && !embeddingModel.isBlank();
    }
}
