package com.aiplatform.knowledge.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动后台补齐切片向量：向量服务未启动/不可达时静默跳过（检索自动回退 BM25）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmbeddingBackfill {

    private final EmbeddingIndexService indexService;

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!indexService.enabled()) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                int missing = indexService.countMissing();
                if (missing == 0) {
                    return;
                }
                log.info("embedding backfill start: {} chunks missing", missing);
                int done = indexService.backfill();
                log.info("embedding backfill done: {} chunks embedded (model={})", done, indexService.model());
            } catch (Exception e) {
                log.warn("embedding backfill skipped (vector service unavailable?): {}", e.getMessage());
            }
        }, "embedding-backfill");
        t.setDaemon(true);
        t.start();
    }
}
