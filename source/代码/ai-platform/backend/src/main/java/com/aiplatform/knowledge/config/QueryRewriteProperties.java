package com.aiplatform.knowledge.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 查询改写配置：检索前调用对话模型（默认模型）把口语化问题改写成检索友好形式，
 * 原问题与改写问题多路召回后合并去重再走融合 / 重排；模型不可用或超时自动降级为原问题检索。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.query-rewrite")
public class QueryRewriteProperties {

    /** 是否启用查询改写 */
    private boolean enabled = true;

    /** 单次改写调用超时（秒），超时即降级，不阻断检索 */
    private int timeoutSeconds = 10;

    /** 最多生成的改写条数（原问题始终保留并参与召回） */
    private int maxQueries = 2;

    /** 单条改写词最大长度 */
    private int maxChars = 80;
}
