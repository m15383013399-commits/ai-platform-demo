package com.aiplatform.eval.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 评测运行结果明细（逐条用例） */
@Data
public class EvalResult {
    private Long id;
    private Long runId;
    private Long caseId;
    private String question;
    private String answer;
    private String expectedAnswer;
    private String model;
    private String status;
    private String errorMsg;
    private BigDecimal keywordCoverage;
    private String keywordsHit;
    private Integer citationValid;
    private BigDecimal recallAtK;
    private String hitChunkIds;
    private Integer durationMs;
    private Integer promptTokens;
    private Integer completionTokens;
    /** LLM-as-judge 归一化评分 0~1 */
    private BigDecimal judgeScore;
    /** LLM 评审理由 */
    private String judgeReason;
    /** 评审所用模型配置名 */
    private String judgeModel;
    /** 人工标注：1 赞 / 0 中 / -1 踩 */
    private Integer humanScore;
    /** 人工标注备注 */
    private String humanComment;
    private String traceId;
    private LocalDateTime createdAt;
}
