package com.aiplatform.ontology.dto;

import lombok.Data;

/** 提交本体变更申请（发起发布审批） */
@Data
public class ChangeSubmitReq {
    private Long domainId;
    /** 版本标签，如 V1；留空自动取 V{下一个版本号} */
    private String versionLabel;
    /** 变更说明 */
    private String changeNote;
    /** 审批角色编码（需匹配角色才能审批） */
    private String roleCode;
}
