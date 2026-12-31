package com.aiplatform.ontology.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 本体变更申请 VO（列表 / 提交 / 审批返回） */
@Data
public class OntChangeVO {
    private Long id;
    private Long domainId;
    private String domainName;
    private String domainCode;
    /** 变更类型：SCHEMA / DATA_FIX（旧记录缺省按 SCHEMA） */
    private String changeType;
    private String versionLabel;
    private String changeNote;
    private String roleCode;
    /** 审批角色展示名 */
    private String roleName;
    private String status;
    private String summary;
    private Integer typeAdded;
    private Integer typeUpdated;
    private Integer typeRemoved;
    private Integer relAdded;
    private Integer relUpdated;
    private Integer relRemoved;
    private Long submitterId;
    private String submitterName;
    private Long approverId;
    private String approverName;
    private String decisionComment;
    private LocalDateTime decidedAt;
    private Long versionId;
    private String versionTag;
    private LocalDateTime createdAt;
    /** 解析后的前后差异（types / relations 的 added/updated/removed） */
    private Map<String, Object> diff;
    /** 提交后草稿是否又有新改动（仅 PENDING 有意义） */
    private Boolean draftChanged;
    /** 当前用户是否可审批（有 ontology:approve 权限且角色匹配，管理员放行） */
    private Boolean canApprove;
    /** 当前用户是否可撤回（提交人本人或管理员） */
    private Boolean canCancel;
    /** 当前用户是否可编辑/丢弃草稿（DRAFT 且为创建人或管理员且有编辑权限） */
    private Boolean canEdit;
    /** 当前用户是否可一键重提（REJECTED/CANCELED 的数据修复单，创建人或管理员且同异常无未结束修复单） */
    private Boolean canResubmit;

    // ---- 数据修复单（changeType = DATA_FIX） ----
    /** 来源类型：ANOMALY */
    private String sourceType;
    /** 来源异常实例 id / 名称 */
    private Long sourceInstanceId;
    private String sourceInstanceName;
    /** 来源异常属性快照（名称、类型、属性） */
    private Map<String, Object> sourceSnapshot;
    /** 解析后的修复项列表 */
    private List<Map<String, Object>> fixes;
    /** 智能体建议原文 */
    private String suggestionText;
    private Long agentId;
    private String agentName;
    private Long conversationId;
}
