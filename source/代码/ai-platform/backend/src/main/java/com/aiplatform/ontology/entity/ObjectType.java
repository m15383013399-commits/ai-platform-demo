package com.aiplatform.ontology.entity;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class ObjectType {
    private Long id;
    private Long domainId;
    /** 所属版本 id，0 表示当前草稿 */
    private Long versionId;
    private String code;
    private String name;
    private String color;
    private String description;
    private List<PropertyDefinition> properties = List.of();
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
