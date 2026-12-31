package com.aiplatform.ontology.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 本体域（命名空间节点）。
 * 通过 parentId + path（物化路径 '/1/7/12/'）+ level 构成命名空间树。
 */
@Data
public class Domain {
    private Long id;
    private String code;
    private String name;
    private String description;
    /** 父域 id；NULL 表示根节点 */
    private Long parentId;
    /** 物化路径，如 /1/7/12/；子树查询用 path LIKE '/1/7/%' */
    private String path;
    /** 层级深度，根为 0 */
    private Integer level;
    /** ROOT 根 / SHARED 共享语义 / DOMAIN 业务域 */
    private String namespaceType;
    /** 同级排序号 */
    private Integer sortNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 命名空间类型常量 */
    public static final String NS_ROOT = "ROOT";
    public static final String NS_SHARED = "SHARED";
    public static final String NS_DOMAIN = "DOMAIN";

    /** 非数据库字段：子域数量（列表接口填充） */
    private Integer childCount;
    /** 非数据库字段：当前已发布版本号（列表接口填充） */
    private Integer publishedVersion;
    /** 非数据库字段：是否为根节点 */
    public boolean isRoot() {
        return parentId == null;
    }
}
