package com.aiplatform.observe.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.observe.context.TraceContext;
import com.aiplatform.observe.entity.TraceRun;
import com.aiplatform.observe.entity.TraceSpan;
import com.aiplatform.observe.mapper.TraceMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 运行追踪：落库（仅 root 请求）、列表/详情/统计、过期清理 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TraceService {

    private final TraceMapper mapper;

    /** 请求结束时落库；嵌套上下文（智能体 → 工作流）只把 span 汇入根 trace，不重复写 run */
    public void finish(TraceContext.Ctx ctx) {
        if (ctx == null) {
            return;
        }
        try {
            if (ctx.root) {
                LoginUser cur = currentUserOrNull();
                TraceRun r = new TraceRun();
                r.setTraceId(ctx.traceId);
                r.setScene(ctx.scene);
                r.setRefId(ctx.refId);
                r.setRefName(ctx.refName);
                r.setQuestion(ctx.question);
                r.setAnswerPreview(ctx.answerPreview);
                r.setStatus(ctx.status);
                r.setErrorMsg(ctx.errorMsg);
                r.setDurationMs(ctx.durationMs());
                r.setPromptTokens(ctx.promptTokens);
                r.setCompletionTokens(ctx.completionTokens);
                r.setSpanCount(ctx.spanCount());
                r.setUserId(cur == null ? null : cur.getUserId());
                r.setUsername(cur == null ? null : cur.getUsername());
                mapper.insertRun(r);
            }
            // 嵌套上下文与根共享 span 列表：只在根结束时统一落库，避免重复插入
            if (ctx.root) {
                for (TraceSpan s : new ArrayList<>(ctx.spans)) {
                    if (s.getTraceId() == null) {
                        continue;
                    }
                    mapper.insertSpan(s);
                }
            }
        } catch (Exception e) {
            log.warn("trace persist failed (traceId={}): {}", ctx.traceId, e.getMessage());
        } finally {
            TraceContext.clear(ctx);
        }
    }

    public List<TraceRun> list(String scene, int limit) {
        int n = Math.max(1, Math.min(limit, 200));
        return scene == null || scene.isBlank() ? mapper.listRuns(n) : mapper.listByScene(scene, n);
    }

    public TraceRun detail(String traceId) {
        TraceRun r = mapper.getRun(traceId);
        if (r != null) {
            r.setAnswerPreview(r.getAnswerPreview());
        }
        return r;
    }

    public List<TraceSpan> spans(String traceId) {
        return mapper.listSpans(traceId);
    }

    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", mapper.countRuns());
        out.put("errors", mapper.countErrors());
        out.put("last24h", mapper.countLast24h());
        out.put("avgDurationMs", mapper.avgDuration());
        out.put("scenes", mapper.sceneStats());
        return out;
    }

    /** 清理过期追踪（默认保留 30 天），返回删除的 root 数 */
    public int cleanup(int days) {
        int d = Math.max(1, Math.min(days, 3650));
        int removed = mapper.deleteOlderThan(d);
        try {
            mapper.deleteOrphanSpans();
        } catch (Exception e) {
            log.warn("trace orphan span cleanup failed: {}", e.getMessage());
        }
        return removed;
    }

    private LoginUser currentUserOrNull() {
        try {
            return com.aiplatform.auth.UserContext.require();
        } catch (Exception e) {
            return null;
        }
    }
}
