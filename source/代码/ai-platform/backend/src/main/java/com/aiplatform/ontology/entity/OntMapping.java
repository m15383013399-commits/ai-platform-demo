package com.aiplatform.ontology.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OntMapping {
    private Long id;
    private Long domainId;
    private Long datasourceId;
    private String name;
    private String kind;
    private Long targetTypeId;
    private String querySql;
    private String keyCol;
    private String nameCol;
    private String srcKeyCol;
    private String dstKeyCol;
    private String propsCols;
    private Integer status;
    /** 1=同步后清理源端已删除的同步记录（仅 external_key 非空，不碰手工数据） */
    private Integer cleanupMissing;
    private LocalDateTime lastSyncAt;
    private String lastSyncStatus;
    private String lastSyncMsg;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
