package com.aiplatform.ai.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 模型配置列表返回：不返回明文 key，只给脱敏值和 hasKey */
@Data
public class AiModelVO {
    private Long id;
    private String name;
    private String provider;
    private String baseUrl;
    private String model;
    private String apiKeyMask;
    private Boolean hasKey;
    private Double temperature;
    private Integer maxTokens;
    private Integer isDefault;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
