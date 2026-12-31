package com.aiplatform.eval.service;

import com.aiplatform.ai.entity.AiModel;
import com.aiplatform.ai.service.AiClient;
import com.aiplatform.ai.service.AiModelService;
import com.aiplatform.common.BizException;
import com.aiplatform.eval.config.EvalJudgeProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/**
 * LLM-as-judge：用默认对话模型对「问题 + 参考答案 + 实际回答」打分。
 * 输出 0~maxScore 的整数分 + 简短理由，归一化为 0~1 存 judgeScore。
 * 任何失败（未配置模型 / 超时 / 输出不可解析）都返回 null，由调用方忽略，绝不影响评测原指标。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JudgeService {

    private static final String SYSTEM_PROMPT = """
            你是企业 AI 问答系统的评审员。请对「实际回答」相对「问题」和「参考答案」的质量打分。
            评分标准：
            1. 正确性：是否回答了问题、内容与参考答案是否一致、有无明显事实错误；
            2. 完整性：是否覆盖参考答案的关键点；
            3. 相关性：是否答非所问、是否夹杂无关内容。
            若无参考答案，则只依据问题判断回答是否切题、自洽、有帮助。
            输出必须是严格 JSON：{"score": 整数, "reason": "一句话理由"}，score 范围 0~%d（0 最差，%d 最好）。
            不要输出 JSON 以外的任何文字、不要 markdown 代码块。
            """;

    private final EvalJudgeProperties props;
    private final AiClient aiClient;
    private final AiModelService aiModelService;
    private final ObjectMapper om;

    /** 评审结果：score 归一化 0~1；model 为模型配置名；reason 为理由；失败返回 null */
    public JudgeResult judge(String question, String expectedAnswer, String answer) {
        if (!props.isEnabled() || !StringUtils.hasText(answer)) {
            return null;
        }
        try {
            AiModel cfg = aiModelService.requireDefault();
            int max = Math.max(2, props.getMaxScore());
            String system = String.format(SYSTEM_PROMPT, max, max);
            String user = buildUser(question, expectedAnswer, answer);
            AiClient.ChatResult res = aiClient.chat(cfg, AiClient.messages(system, user), 256, 0.0,
                    Math.max(1, props.getTimeoutSeconds()));
            JudgeResult parsed = parse(res.content(), max);
            if (parsed != null) {
                parsed.model = StringUtils.hasText(cfg.getName()) ? cfg.getName() : cfg.getModel();
            }
            return parsed;
        } catch (Exception e) {
            log.warn("llm-as-judge skipped: {}", e.getMessage());
            return null;
        }
    }

    private String buildUser(String question, String expectedAnswer, String answer) {
        StringBuilder sb = new StringBuilder();
        sb.append("问题：").append(trim(question, 1500)).append("\n\n");
        if (StringUtils.hasText(expectedAnswer)) {
            sb.append("参考答案：").append(trim(expectedAnswer, 2500)).append("\n\n");
        } else {
            sb.append("参考答案：（无）\n\n");
        }
        sb.append("实际回答：").append(trim(answer, 2500));
        return sb.toString();
    }

    /** 解析 JSON，兼容 ```json 包裹与前后说明文字中截取第一个 {...} */
    JudgeResult parse(String content, int max) {
        if (!StringUtils.hasText(content)) {
            return null;
        }
        String json = content.trim();
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start >= 0 && end > start) {
            json = json.substring(start, end + 1);
        } else {
            return null;
        }
        try {
            JsonNode node = om.readTree(json);
            int score = node.path("score").asInt(Integer.MIN_VALUE);
            if (score < 0 || score > max) {
                return null;
            }
            String reason = node.path("reason").asText("");
            if (reason.length() > 1000) {
                reason = reason.substring(0, 1000);
            }
            BigDecimal normalized = BigDecimal.valueOf(score)
                    .divide(BigDecimal.valueOf(max), 4, RoundingMode.HALF_UP);
            return new JudgeResult(normalized, reason);
        } catch (Exception e) {
            log.warn("llm-as-judge parse failed: {}", e.getMessage());
            return null;
        }
    }

    private static String trim(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    /** 评审结果：score 为归一化 0~1 */
    public static class JudgeResult {
        public BigDecimal score;
        public String reason;
        public String model;

        public JudgeResult(BigDecimal score, String reason) {
            this.score = score;
            this.reason = reason;
        }
    }
}
