package com.aiplatform.eval.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 评测用例 */
@Data
public class EvalCase {
    private Long id;
    private Long datasetId;
    private String question;
    private String expectedAnswer;
    private String keywords;
    private String expectedChunkIds;
    private Integer sort;
    private LocalDateTime createdAt;
}
