package com.aiplatform.ai.dto;

import lombok.Data;

/** 模型配置新增 / 修改 / 测试入参；修改或测试时 apiKey 留空表示沿用已保存的 Key */
@Data
public class AiModelReq {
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
}
