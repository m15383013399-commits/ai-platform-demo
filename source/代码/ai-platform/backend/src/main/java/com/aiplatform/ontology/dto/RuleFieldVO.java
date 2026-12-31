package com.aiplatform.ontology.dto;

import lombok.Data;

/** 规则字段候选：对象类型实例属性（props_json 的 key），标注是否为数值型（可参与阈值比较） */
@Data
public class RuleFieldVO {
    private String key;
    private String sample;
    private boolean numeric;
}
