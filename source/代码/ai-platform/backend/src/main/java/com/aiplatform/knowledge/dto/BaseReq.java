package com.aiplatform.knowledge.dto;

import lombok.Data;

@Data
public class BaseReq {
    private String code;
    private String name;
    private String description;
    private Long orgId;
    private Integer status;
}
