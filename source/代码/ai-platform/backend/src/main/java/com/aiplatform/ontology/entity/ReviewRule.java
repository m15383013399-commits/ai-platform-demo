package com.aiplatform.ontology.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 审查指标规则：按对象属性阈值自动判定异常，命中时生成 ANOMALY 实例及关系 */
@Data
public class ReviewRule {
    private Long id;
    private Long domainId;
    /** 规则编码（域内唯一；生成异常/边的 external_key 前缀 RULE:{code}:） */
    private String code;
    private String name;
    /** 检测对象类型 id（如条款 CLAUSE） */
    private Long objectTypeId;
    /** 参与比较的属性名（实例 props_json 的 key，如 预付款比例(%)） */
    private String fieldKey;
    /** 比较类型：NUMERIC 数值（默认，历史规则）/ TEXT 文本 / CROSS_FIELD 同实例跨字段 */
    private String valueType;
    /** GT / GTE / LT / LTE / EQ / BETWEEN（数值）；TEXT 另支持 NE / CONTAINS / NOT_CONTAINS / IN / EMPTY / NOT_EMPTY */
    private String operator;
    private BigDecimal threshold;
    /** BETWEEN 的上限 */
    private BigDecimal threshold2;
    /** TEXT：文本比较目标值 */
    private String textValue;
    /** CROSS_FIELD：对比的同实例另一属性名 */
    private String compareField;
    /** 修复写入的属性名，默认等于 fieldKey */
    private String fixField;
    /** TEXT：合规值；CROSS_FIELD：可覆盖推导出的边界值 */
    private String fixValue;
    /** 严重程度：高/中/低 */
    private String severity;
    /** 异常实例名称模板（留空用规则名称；支持 {name} {field} {value} {threshold} {threshold2}） */
    private String anomalyName;
    /** 异常描述模板（同上占位符） */
    private String anomalyDesc;
    /** 依据制度（POLICY 实例 external_key），可空 */
    private String policyCode;
    /** 1启用 0停用 */
    private Integer status;
    private LocalDateTime lastRunAt;
    private Integer lastHitCount;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
