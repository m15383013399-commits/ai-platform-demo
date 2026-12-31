package com.aiplatform.agent.dto;

import lombok.Data;

import java.util.Map;

/** 参与本次回答的本体实例 */
@Data
public class OntInstanceFact {
    private Long id;
    private String typeCode;
    private String typeName;
    /** 属性：属性名 -> 值（按 JSON 原类型） */
    private Map<String, Object> props;
    private String name;
    /** 所属本体域名称（多域绑定时用于区分来源） */
    private String domainName;
}
