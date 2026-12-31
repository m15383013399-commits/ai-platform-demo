package com.aiplatform.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** SSE 流式输出专用线程池：模型生成在独立线程执行，不占用容器请求线程 */
@Configuration
public class StreamConfig {

    @Bean("streamExecutor")
    public ThreadPoolTaskExecutor streamExecutor(@Value("${app.stream.pool-size:8}") int poolSize) {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        int n = Math.max(2, poolSize);
        ex.setCorePoolSize(n);
        ex.setMaxPoolSize(n);
        ex.setQueueCapacity(64);
        ex.setThreadNamePrefix("stream-");
        ex.setWaitForTasksToCompleteOnShutdown(false);
        ex.initialize();
        return ex;
    }
}
