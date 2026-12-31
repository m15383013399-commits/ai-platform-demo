package com.aiplatform.ontology.dto;

import lombok.Data;

import java.util.Map;

@Data
public class EdgeReq {
    private Long id;
    private Long domainId;
    private Long relationTypeId;
    private Long srcInstanceId;
    private Long dstInstanceId;
    private Map<String, Object> props;
}
