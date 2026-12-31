package com.aiplatform.agent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 长对话会话摘要配置：历史消息超过阈值时用默认模型把较早对话压缩成摘要写入 session，
 * 之后只向模型提供「摘要 + 最近 keepRounds 轮」；模型不可用 / 超时自动降级，不影响对话。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.conversation-summary")
public class ConversationSummaryProperties {

    /** 是否启用会话摘要 */
    private boolean enabled = true;

    /** 触发摘要的消息条数阈值（不含本轮提问）；超过后才压缩较早消息 */
    private int triggerMessages = 12;

    /** 摘要后保留的最近对话轮次（1 轮 = 用户提问 + 助手回答 2 条） */
    private int keepRounds = 3;

    /** 摘要生成调用超时（秒），超时即降级，不阻断对话 */
    private int timeoutSeconds = 10;

    /** 摘要最大字符数（写入库并对模型展示的上限） */
    private int maxChars = 800;
}
