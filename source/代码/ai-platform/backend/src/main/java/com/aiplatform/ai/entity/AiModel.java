package com.aiplatform.ai.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 对话模型配置（页面配置，OpenAI 兼容 /chat/completions 接口）。
 * apiKey 落库保存，接口返回时只给脱敏值。
 */
@Data
public class AiModel {
    private Long id;
    private String name;
    private String provider;
    private String baseUrl;
    private String model;
    private String apiKey;
    private Double temperature;
    private Integer maxTokens;
    private Integer isDefault;
    private Integer status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
