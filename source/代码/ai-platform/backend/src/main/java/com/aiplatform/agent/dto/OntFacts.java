package com.aiplatform.agent.dto;

import lombok.Data;

import java.util.List;

/** 本体召回快照：域 + 实例 + 关系（落 agent_message.facts_json，历史回看与接口返回共用） */
@Data
public class OntFacts {
    /** 兼容字段：首个本体域 id（等于 domainIds[0]） */
    private Long domainId;
    /** 参与召回的本体域 id 列表（多域时按顺序合并） */
    private List<Long> domainIds;
    /** 参与召回的本体域名称，多域用「、」连接 */
    private String domainName;
    private List<OntInstanceFact> instances;
    private List<OntEdgeFact> edges;
    /** 图谱种子召回时的锚点实例 id / 名称 / 类型名（关键词召回时为空） */
    private Long seedId;
    private String seedName;
    private String seedTypeName;
    /** 批量种子解读：本次作为锚点的全部实例 id / 名称（单个种子时 seedId/seedName 仍保留） */
    private List<Long> seedIds;
    private List<String> seedNames;
}
