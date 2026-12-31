package com.aiplatform.eval.dto;

import lombok.Data;

import java.util.List;

/** 评测集入参：可带用例数组，创建/编辑时整组保存 */
@Data
public class DatasetReq {
    private String name;
    /** QA / AGENT */
    private String scene;
    private Long kbId;
    private Long agentId;
    private Integer topK;
    private String description;
    private Integer status;
    private List<CaseReq> cases;

    @Data
    public static class CaseReq {
        private String question;
        private String expectedAnswer;
        private String keywords;
        private String expectedChunkIds;
        private Integer sort;
    }
}
