package com.aiplatform.observe.context;

import com.aiplatform.observe.entity.TraceSpan;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 运行追踪上下文（ThreadLocal 贯穿一次请求）。
 * 入口用 {@link #begin} 开 trace，阶段用 {@link #span} 包住代码块（try-with-resources），
 * 结束后由 TraceService.finish 落库。嵌套调用（智能体 → 工作流）共享同一 trace，span 挂到当前父 span 下。
 */
public final class TraceContext {

    private static final ThreadLocal<Ctx> CURRENT = new ThreadLocal<>();
    private static final ObjectMapper OM = new ObjectMapper();

    public static final String SCENE_AGENT = "AGENT_CHAT";
    public static final String SCENE_QA = "KB_QA";
    public static final String SCENE_WORKFLOW = "WORKFLOW_RUN";

    public static final class Ctx {
        public final String traceId;
        public final String scene;
        public final Long refId;
        public String refName;
        public final String question;
        public final boolean root;
        private final Ctx rootCtx;
        public final List<TraceSpan> spans;
        final Deque<String> stack;
        long startNanos = System.nanoTime();
        public volatile int promptTokens;
        public volatile int completionTokens;
        public volatile String status = "OK";
        public volatile String errorMsg;
        public volatile String answerPreview;

        private Ctx(String traceId, String scene, Long refId, String refName, String question,
                    boolean root, Ctx rootCtx, List<TraceSpan> spans, Deque<String> stack) {
            this.traceId = traceId;
            this.scene = scene;
            this.refId = refId;
            this.refName = refName;
            this.question = question;
            this.root = root;
            this.rootCtx = rootCtx;
            this.spans = spans;
            this.stack = stack;
        }

        public void addTokens(int prompt, int completion) {
            promptTokens += prompt;
            completionTokens += completion;
            if (rootCtx != null) {
                rootCtx.promptTokens += prompt;
                rootCtx.completionTokens += completion;
            }
        }

        public void markError(String msg) {
            status = "ERROR";
            if (errorMsg == null && msg != null && !msg.isBlank()) {
                errorMsg = msg.length() > 900 ? msg.substring(0, 900) : msg;
            }
            if (rootCtx != null) {
                rootCtx.markError(msg);
            }
        }

        public void setAnswerPreview(String answer) {
            String v = answer == null ? null : (answer.length() > 500 ? answer.substring(0, 500) : answer);
            answerPreview = v;
            if (rootCtx != null) {
                rootCtx.answerPreview = v;
            }
        }

        /**
         * 回填对象名称（智能体名 / 知识库名）。
         * begin() 时业务对象往往还没解析出来（如 agent 要等权限校验后才拿到实体），
         * 故提供此方法在解析完成后补写；嵌套上下文同时同步到根上下文。
         */
        public void setRefName(String name) {
            if (name == null || name.isBlank()) {
                return;
            }
            refName = name;
            if (rootCtx != null) {
                rootCtx.refName = name;
            }
        }

        public int spanCount() {
            return spans.size();
        }

        public int durationMs() {
            return (int) Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
        }
    }

    /** 开一条追踪；当前线程已有追踪时返回非 root 上下文，span 汇入同一个 traceId */
    public static Ctx begin(String scene, Long refId, String refName, String question) {
        Ctx cur = CURRENT.get();
        if (cur != null) {
            Ctx root = cur.root ? cur : cur.rootCtx;
            return new Ctx(cur.traceId, scene, refId, refName, question, false, root, cur.spans, cur.stack);
        }
        Ctx root = new Ctx(UUID.randomUUID().toString(), scene, refId, refName,
                clip(question, 500), true, null, new ArrayList<>(), new ArrayDeque<>());
        CURRENT.set(root);
        return root;
    }

    public static Ctx current() {
        return CURRENT.get();
    }

    public static String currentTraceId() {
        Ctx c = CURRENT.get();
        return c == null ? null : c.traceId;
    }

    /** 清除根上下文（嵌套调用不清除） */
    public static void clear(Ctx ctx) {
        if (ctx != null && ctx.root && CURRENT.get() == ctx) {
            CURRENT.remove();
        }
    }

    /**
     * 为并行分支派生一个独立上下文（在父线程调用，随后 attach 到工作线程）：
     * 共享 traceId 与起始时间，父 Ctx 的 span 栈快照保证分支 span 挂在当前节点 span 下；
     * 子上下文 rootCtx 置空（不直接回写父/根计数，避免多线程竞争），结束后由 merge 汇回。
     */
    public static Ctx fork(Ctx parent) {
        if (parent == null) {
            return null;
        }
        Ctx child = new Ctx(parent.traceId, parent.scene, parent.refId, parent.refName,
                parent.question, false, null, new ArrayList<>(), new ArrayDeque<>());
        child.startNanos = parent.startNanos;
        child.stack.addAll(parent.stack);
        return child;
    }

    /** 把 fork 出的上下文挂到当前线程（工作线程） */
    public static void attach(Ctx forkCtx) {
        if (forkCtx != null) {
            CURRENT.set(forkCtx);
        }
    }

    /** 工作线程结束时清理挂载的子上下文 */
    public static void detach(Ctx forkCtx) {
        if (forkCtx != null && CURRENT.get() == forkCtx) {
            CURRENT.remove();
        }
    }

    /**
     * 分支完成后在父线程汇回：span 并入父上下文，token 计数通过 addTokens 累加到父（并沿根上下文传播）。
     * 仅对已完成的分支调用，未完成/被取消的分支不要 merge（worker 可能仍在写）。
     */
    public static void merge(Ctx parent, Ctx child) {
        if (parent == null || child == null) {
            return;
        }
        if (child.spans != null && !child.spans.isEmpty()) {
            parent.spans.addAll(child.spans);
        }
        parent.addTokens(child.promptTokens, child.completionTokens);
    }

    /** 开一个阶段 span；没有追踪上下文时返回空操作 span */
    public static Span span(String kind, String name) {
        Ctx ctx = CURRENT.get();
        if (ctx == null) {
            return Span.NOOP;
        }
        return new Span(ctx, kind, name);
    }

    public static final class Span implements AutoCloseable {
        private static final Span NOOP = new Span();
        private final Ctx ctx;
        private final String spanId = UUID.randomUUID().toString();
        private final String parent;
        private final String kind;
        private final String name;
        private final long startNanos;
        private String detailJson;
        private String status = "OK";
        private String errorMsg;
        private boolean closed;

        private Span() {
            this.ctx = null;
            this.parent = null;
            this.kind = null;
            this.name = null;
            this.startNanos = 0;
        }

        private Span(Ctx ctx, String kind, String name) {
            this.ctx = ctx;
            this.parent = ctx.stack.peek();
            this.kind = kind;
            this.name = name;
            this.startNanos = System.nanoTime();
            ctx.stack.push(spanId);
        }

        public Span detail(Map<String, Object> detail) {
            if (ctx == null || detail == null || detail.isEmpty()) {
                return this;
            }
            try {
                String json = OM.writeValueAsString(detail);
                detailJson = json.length() > 2000 ? json.substring(0, 2000) + "…" : json;
            } catch (Exception ignored) {
            }
            return this;
        }

        public Span error(String msg) {
            this.status = "ERROR";
            this.errorMsg = clip(msg, 480);
            return this;
        }

        public Span status(String s) {
            this.status = s == null ? "OK" : s;
            return this;
        }

        @Override
        public void close() {
            if (closed || ctx == null) {
                return;
            }
            closed = true;
            ctx.stack.remove(spanId);
            TraceSpan s = new TraceSpan();
            s.setTraceId(ctx.traceId);
            s.setSpanId(spanId);
            s.setParentSpan(parent);
            s.setKind(kind);
            s.setName(name);
            s.setStatus(status);
            s.setStartMs((int) Math.max(0, (startNanos - ctx.startNanos) / 1_000_000));
            s.setDurationMs((int) Math.max(0, (System.nanoTime() - startNanos) / 1_000_000));
            s.setDetailJson(detailJson);
            s.setErrorMsg(errorMsg);
            ctx.spans.add(s);
        }
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) : s;
    }

    private TraceContext() {
    }
}
