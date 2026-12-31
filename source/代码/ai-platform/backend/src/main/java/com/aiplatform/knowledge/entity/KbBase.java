package com.aiplatform.knowledge.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class KbBase {
    private Long id;
    private Long orgId;
    private String code;
    private String name;
    private String description;
    private Integer status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
