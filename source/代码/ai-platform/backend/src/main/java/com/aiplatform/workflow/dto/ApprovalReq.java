package com.aiplatform.workflow.dto;

import lombok.Data;

/** 审批操作请求 */
@Data
public class ApprovalReq {
    /** APPROVE 通过 / REJECT 驳回 */
    private String decision;
    /** 审批意见（可空） */
    private String comment;
}
