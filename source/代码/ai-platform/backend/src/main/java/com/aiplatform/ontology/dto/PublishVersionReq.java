package com.aiplatform.ontology.dto;

import lombok.Data;

/** 发布本体版本请求 */
@Data
public class PublishVersionReq {
    /** 目标本体域 */
    private Long domainId;
    /** 版本标签，如 V1 / 2026Q1；留空自动取 V{序号} */
    private String versionLabel;
    /** 变更说明 */
    private String changeNote;
}
