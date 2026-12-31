package com.aiplatform.ontology.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class DatasourceVO {
    private Long id;
    private String code;
    private String name;
    private String dbType;
    private String jdbcUrl;
    private String username;
    private Boolean hasPassword;
    private Integer status;
    private Integer mappingCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
