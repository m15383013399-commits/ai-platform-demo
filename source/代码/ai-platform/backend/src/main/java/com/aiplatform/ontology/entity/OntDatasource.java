package com.aiplatform.ontology.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OntDatasource {
    private Long id;
    private String code;
    private String name;
    private String dbType;
    private String jdbcUrl;
    private String username;
    private String passwordEnc;
    private Integer status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
