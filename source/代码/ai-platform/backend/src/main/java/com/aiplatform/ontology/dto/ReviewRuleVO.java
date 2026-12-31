package com.aiplatform.ontology.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class ReviewRuleVO {
    private Long id;
    private Long domainId;
    private String code;
    private String name;
    private Long objectTypeId;
    private String objectTypeName;
    private String fieldKey;
    private String valueType;
    private String operator;
    private BigDecimal threshold;
    private BigDecimal threshold2;
    private String textValue;
    private String compareField;
    private String fixField;
    private String fixValue;
    private String severity;
    private String anomalyName;
    private String anomalyDesc;
    private String policyCode;
    private String policyName;
    private Integer status;
    private LocalDateTime lastRunAt;
    private Integer lastHitCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
