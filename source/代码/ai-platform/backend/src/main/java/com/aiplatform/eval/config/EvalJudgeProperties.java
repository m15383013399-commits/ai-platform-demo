package com.aiplatform.eval.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** LLM-as-judge 配置：评测运行后用默认对话模型对每条回答打分，失败不影响原指标 */
@Data
@Component
@ConfigurationProperties(prefix = "app.eval-judge")
public class EvalJudgeProperties {
    /** 是否启用 LLM 评审 */
    private boolean enabled = true;
    /** 单次评审调用超时（秒） */
    private int timeoutSeconds = 20;
    /** 模型评分上限（输出按此归一化到 0~1） */
    private int maxScore = 10;
}
