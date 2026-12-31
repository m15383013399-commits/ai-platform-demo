package com.aiplatform.ontology.dto;

import lombok.Data;

import java.util.List;

/** 保存数据修复草稿（编辑修复值与变更说明、审批角色） */
@Data
public class FixDraftUpdateReq {
    /** 变更说明 */
    private String changeNote;
    /** 预选审批角色（可空，提交时必填） */
    private String roleCode;
    /** 修复项的新值，按 instanceId + field 匹配草稿中的修复项 */
    private List<FixValue> fixes;

    @Data
    public static class FixValue {
        private Long instanceId;
        private String field;
        /** 修复后的属性值（字符串形式，写入实例时按数值/文本自动转换） */
        private String after;
    }
}
