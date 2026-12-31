package com.aiplatform.eval.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 评测运行记录（汇总指标） */
@Data
public class EvalRun {
    private Long id;
    private Long datasetId;
    private String datasetName;
    private String scene;
    /** RUNNING / OK / ERROR */
    private String status;
    private Integer totalCases;
    private Integer successCases;
    private BigDecimal avgKeywordCoverage;
    private BigDecimal citationValidRate;
    private BigDecimal recallAtK;
    private BigDecimal noAnswerRate;
    private Integer avgDurationMs;
    private Integer p95DurationMs;
    private Integer avgPromptTokens;
    private Integer avgCompletionTokens;
    /** LLM 评审分均值 0~1 */
    private BigDecimal avgJudgeScore;
    /** 成功评审的用例数 */
    private Integer judgeCount;
    /** 已人工标注的用例数 */
    private Integer humanReviewed;
    private String errorMsg;
    private Long userId;
    private String username;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    /** 非数据库字段：详情时加载 */
    private java.util.List<EvalResult> results;
}
