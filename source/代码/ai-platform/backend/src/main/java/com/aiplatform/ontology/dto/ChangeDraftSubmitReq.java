package com.aiplatform.ontology.dto;

import lombok.Data;

/** 提交数据修复草稿进入待审批 */
@Data
public class ChangeDraftSubmitReq {
    /** 审批角色编码（需具备 ontology:approve 权限） */
    private String roleCode;
    /** 变更说明（可选，覆盖草稿中的说明） */
    private String changeNote;
}
