package com.aiplatform.ontology.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 本体版本（schema 快照）。
 * 发布时冻结当时的「对象类型 + 关系类型」集合，发布后不可变；后续改动进入新的草稿版本。
 */
@Data
public class OntologyVersion {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_ARCHIVED = "ARCHIVED";

    private Long id;
    private Long domainId;
    /** 域内版本号，从 1 递增 */
    private Integer versionNo;
    /** 版本标签，如 V1 / 2026Q1 */
    private String versionLabel;
    /** DRAFT 草稿 / PUBLISHED 已发布 / ARCHIVED 已归档 */
    private String status;
    /** 发布时的 schema 快照（对象类型 + 关系类型） */
    private String snapshotJson;
    /** 快照内容 sha256 */
    private String sha256;
    private Integer typeCount;
    private Integer relationCount;
    private String changeNote;
    private Long publishedBy;
    private LocalDateTime publishedAt;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 非数据库字段：所属域名 */
    private String domainName;
    /** 非数据库字段：所属域编码 */
    private String domainCode;
    /** 非数据库字段：发布人用户名 */
    private String publishedByName;
    /** 非数据库字段：版本号展示，如 V3 */
    public String getVersionTag() {
        return "V" + (versionNo == null ? 0 : versionNo);
    }
}
