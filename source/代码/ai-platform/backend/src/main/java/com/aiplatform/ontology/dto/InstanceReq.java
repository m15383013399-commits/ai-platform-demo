package com.aiplatform.ontology.dto;

import lombok.Data;

import java.util.Map;

@Data
public class InstanceReq {
    private Long id;
    private Long domainId;
    private Long objectTypeId;
    private String name;
    private Map<String, Object> props;
}
