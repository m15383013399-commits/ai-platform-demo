package com.aiplatform.ontology.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OntSyncLog {
    private Long id;
    private Long mappingId;
    private Long domainId;
    private String status;
    private Integer totalRows;
    private Integer createdCnt;
    private Integer updatedCnt;
    private Integer skippedCnt;
    private Integer deletedCnt;
    private String errorMsg;
    private Long durationMs;
    private LocalDateTime createdAt;
}
