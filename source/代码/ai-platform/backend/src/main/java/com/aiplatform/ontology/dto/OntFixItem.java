package com.aiplatform.ontology.dto;

import lombok.Data;

/**
 * 数据修复项：把某个实例的某个属性由 before 调整为 after。
 * 由后端根据异常来源规则与命中对象自动推导，草稿中可编辑 after。
 */
@Data
public class OntFixItem {
    /** 待修正的实例 id（规则命中的对象实例，如条款） */
    private Long instanceId;
    private String instanceName;
    /** 实例所属对象类型名称 */
    private String typeName;
    /** 属性名（props_json 的 key） */
    private String field;
    /** 原值（字符串展示） */
    private String before;
    /** 修复后的值（字符串；写入实例时数值自动转数字） */
    private String after;
    /** 来源规则 */
    private Long ruleId;
    private String ruleCode;
    private String ruleName;
    /** 约束说明，如「> 30」 */
    private String thresholdLabel;
    /** 推导原因（给审批人看） */
    private String reason;
}
