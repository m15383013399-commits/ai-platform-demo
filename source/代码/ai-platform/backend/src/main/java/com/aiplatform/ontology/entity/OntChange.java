package com.aiplatform.ontology.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 本体变更申请单（P1-2 变更与发布工作流）。
 *
 * 生命流程：提交时冻结当前草稿快照（after_json）与基线快照（before_json）并算出 diff；
 * 待审批（PENDING）→ 通过（APPROVED，按 after_json 发布新版本）/ 驳回（REJECTED）/ 撤回（CANCELED）。
 * 审批期间草稿可继续编辑，但本次审批只发布提交时冻结的内容。
 */
@Data
public class OntChange {

    /** 模型变更：草稿 schema vs 已发布基线，通过后发布新版本 */
    public static final String TYPE_SCHEMA = "SCHEMA";
    /** 数据修复：采纳智能体解读建议，修正异常命中对象属性；通过后应用修复并重跑审查规则 */
    public static final String TYPE_DATA_FIX = "DATA_FIX";

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_CANCELED = "CANCELED";
    /** 内部占位：审批并发认领中（事务提交前不会对外可见为终态） */
    public static final String STATUS_APPROVING = "APPROVING";

    /** 来源：由审查规则判定的异常实例 */
    public static final String SOURCE_ANOMALY = "ANOMALY";

    private Long id;
    private Long domainId;
    /** 申请发布的版本标签，如 V1 / 2026Q1；数据修复单为空 */
    private String versionLabel;
    /** 变更类型：SCHEMA / DATA_FIX */
    private String changeType;
    /** 来源类型：ANOMALY（异常实例） */
    private String sourceType;
    /** 来源实例 id（异常实例） */
    private Long sourceInstanceId;
    /** 来源实例名称（异常名称） */
    private String sourceInstanceName;
    /** 来源实例快照 JSON（采纳时的类型与属性，供审批单展示） */
    private String sourceSnapshotJson;
    /** 修复草稿内容 JSON：{ fixes: [...], } */
    private String fixJson;
    /** 智能体建议原文（解读回答） */
    private String suggestionText;
    /** 生成建议的智能体 */
    private Long agentId;
    private String agentName;
    /** 关联对话 id */
    private Long conversationId;
    /** 变更说明 */
    private String changeNote;
    /** 审批角色编码：ADMIN / ORG_ADMIN / MODELER ... */
    private String roleCode;
    /** PENDING / APPROVED / REJECTED / CANCELED */
    private String status;
    /** 上一次发布版本快照（无发布版本时为空 schema） */
    private String beforeJson;
    /** 提交时冻结的草稿快照（审批通过时按此发布） */
    private String afterJson;
    /** 前后快照 diff（JSON） */
    private String diffJson;
    /** after_json 的 sha256（用于判断提交后草稿是否有新改动） */
    private String snapshotSha256;
    /** 人类可读摘要 */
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
    /** 审批通过后生成的 ont_version.id */
    private Long versionId;
    /** 审批通过后生成的版本标签，如 V1 */
    private String versionTag;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // ---- 非数据库字段 ----
    private String domainName;
    private String domainCode;
}
