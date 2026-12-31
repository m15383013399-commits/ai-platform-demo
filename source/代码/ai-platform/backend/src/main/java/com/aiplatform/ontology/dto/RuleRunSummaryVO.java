package com.aiplatform.ontology.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 一次规则检测的汇总结果 */
@Data
public class RuleRunSummaryVO {
    private int ruleCount;
    private int totalScanned;
    private int totalHit;
    private int totalCreated;
    private int totalUpdated;
    private int totalRemoved;
    private LocalDateTime ranAt;
    private List<RuleRunVO> results = new ArrayList<>();
}
