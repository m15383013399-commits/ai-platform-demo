package com.aiplatform.agent.dto;

import lombok.Data;

/** 参与本次回答的本体关系（边） */
@Data
public class OntEdgeFact {
    private String relationCode;
    private String relationName;
    private String srcName;
    private String srcTypeName;
    private String dstName;
    private String dstTypeName;
}
