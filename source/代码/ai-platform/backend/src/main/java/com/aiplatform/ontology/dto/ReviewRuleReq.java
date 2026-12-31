package com.aiplatform.ontology.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class ReviewRuleReq {
    private Long domainId;
    private String code;
    private String name;
    private Long objectTypeId;
    private String fieldKey;
    /** NUMERIC（默认）/ TEXT / CROSS_FIELD */
    private String valueType;
    private String operator;
    private BigDecimal threshold;
    private BigDecimal threshold2;
    /** TEXT：文本比较目标值 */
    private String textValue;
    /** CROSS_FIELD：对比的同实例另一属性名 */
    private String compareField;
    /** 修复写入的属性名，默认等于 fieldKey */
    private String fixField;
    /** TEXT：合规值；CROSS_FIELD：可覆盖边界值 */
    private String fixValue;
    private String severity;
    private String anomalyName;
    private String anomalyDesc;
    private String policyCode;
    private Integer status;
}
