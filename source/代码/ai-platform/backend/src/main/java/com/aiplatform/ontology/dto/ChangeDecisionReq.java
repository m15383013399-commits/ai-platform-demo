package com.aiplatform.ontology.dto;

import lombok.Data;

/** 本体变更审批决定 */
@Data
public class ChangeDecisionReq {
    /** APPROVE 通过并发布 / REJECT 驳回 */
    private String decision;
    /** 审批意见（驳回时必填） */
    private String comment;
}
