package com.aiplatform.ontology.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 单条规则的检测结果 */
@Data
public class RuleRunVO {
    private Long ruleId;
    private String ruleCode;
    private String ruleName;
    private int scanned;
    /** 字段缺失或非数值而跳过的实例数 */
    private int noValue;
    private int hit;
    private int created;
    private int updated;
    private int unchanged;
    private int removed;
    private List<String> warnings = new ArrayList<>();
    private List<HitVO> hits = new ArrayList<>();

    @Data
    public static class HitVO {
        private Long instanceId;
        private String instanceName;
        private String fieldValue;
        private String anomalyName;
        private String anomalyDesc;
        private Long anomalyInstanceId;
        private boolean newlyCreated;
    }
}
