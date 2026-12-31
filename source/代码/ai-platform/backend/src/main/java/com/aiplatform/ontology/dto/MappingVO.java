package com.aiplatform.ontology.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

@Data
public class MappingVO {
    private Long id;
    private Long domainId;
    private Long datasourceId;
    private String datasourceName;
    private String name;
    private String kind;
    private Long targetTypeId;
    private String targetTypeName;
    private String targetTypeCode;
    private String querySql;
    private String keyCol;
    private String nameCol;
    private String srcKeyCol;
    private String dstKeyCol;
    private Map<String, String> propsCols;
    private Integer status;
    private Boolean cleanupMissing;
    private LocalDateTime lastSyncAt;
    private String lastSyncStatus;
    private String lastSyncMsg;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
