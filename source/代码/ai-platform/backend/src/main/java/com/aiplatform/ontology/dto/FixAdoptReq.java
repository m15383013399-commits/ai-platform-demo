package com.aiplatform.ontology.dto;

import lombok.Data;

/** 采纳智能体解读建议：以异常实例为来源生成数据修复变更草稿 */
@Data
public class FixAdoptReq {
    /** 本体域 id */
    private Long domainId;
    /** 源异常实例 id */
    private Long anomalyInstanceId;
    /** 生成建议的智能体（信息展示 + 追溯） */
    private Long agentId;
    private String agentName;
    /** 关联的智能体对话 id */
    private Long conversationId;
    /** 智能体解读回答原文 */
    private String suggestion;
}
