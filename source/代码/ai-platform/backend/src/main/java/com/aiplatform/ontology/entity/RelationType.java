package com.aiplatform.ontology.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class RelationType {
    private Long id;
    private Long domainId;
    /** 所属版本 id；NULL 表示当前草稿（未发布的活类型） */
    private Long versionId;
    private String code;
    private String name;
    private Long srcTypeId;
    private Long dstTypeId;
    private String description;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
