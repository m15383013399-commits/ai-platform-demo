package com.aiplatform.ontology.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OntEdge {
    private Long id;
    private Long domainId;
    private Long relationTypeId;
    private Long srcInstanceId;
    private Long dstInstanceId;
    private String propsJson;
    /** 外部业务主键（映射同步幂等用：srcKey->dstKey；手工创建为 null） */
    private String externalKey;
    /** 归属映射 id（最近一次由哪个映射同步写入；手工创建为 null，清理只删本映射的） */
    private Long mappingId;
    private LocalDateTime createdAt;
}
