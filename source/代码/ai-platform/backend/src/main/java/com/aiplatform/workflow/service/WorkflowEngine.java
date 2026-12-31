package com.aiplatform.workflow.service;

import com.aiplatform.agent.dto.OntEdgeFact;
import com.aiplatform.agent.dto.OntFacts;
import com.aiplatform.agent.dto.OntInstanceFact;
import com.aiplatform.agent.service.AgentContextService;
import com.aiplatform.ai.entity.AiModel;
import com.aiplatform.ai.service.AiClient;
import com.aiplatform.ai.service.AiModelService;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.dto.SearchHitVO;
import com.aiplatform.knowledge.dto.SearchReq;
import com.aiplatform.knowledge.service.KbService;
import com.aiplatform.observe.context.TraceContext;
import com.aiplatform.observe.service.TraceService;
import com.aiplatform.tool.dto.ToolCallFact;
import com.aiplatform.tool.dto.ToolParam;
import com.aiplatform.tool.entity.ToolDef;
import com.aiplatform.tool.service.ToolService;
import com.aiplatform.workflow.dto.NodeRunVO;
import com.aiplatform.workflow.dto.WorkflowGraph;
import com.aiplatform.workflow.dto.WorkflowRunReq;
import com.aiplatform.workflow.dto.WorkflowRunVO;
import com.aiplatform.workflow.entity.WorkflowApproval;
import com.aiplatform.workflow.entity.WorkflowDef;
import com.aiplatform.workflow.entity.WorkflowRun;
import com.aiplatform.workflow.mapper.WorkflowApprovalMapper;
import com.aiplatform.workflow.mapper.WorkflowDefMapper;
import com.aiplatform.workflow.mapper.WorkflowRunMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 工作流 DAG 执行引擎（一期，无环有向图，顺序求值）：
 * 开始 start → 知识库检索 kb / 本体检索 ont / 工具 tool → 大模型 llm → 条件分支 condition → 输出 output。
 * - 节点配置里的字符串支持 {{节点id.字段}} 变量替换（如 {{start.question}}、{{kb_1.text}}、{{ont_1.count}}）；
 * - LLM 节点默认自动汇总上游已执行成功的 kb / ont / tool 节点结果作为上下文；
 * - 条件分支按出边 sourceHandle = true / false 决定走哪一支，未命中分支及下游节点标记 SKIPPED；
 * - 任一节点失败即终止后续节点，运行记录仍保存（含逐节点明细）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowEngine {

    public static final String NODE_START = "start";
    public static final String NODE_KB = "kb";
    public static final String NODE_ONT = "ont";
    public static final String NODE_TOOL = "tool";
    public static final String NODE_LLM = "llm";
    public static final String NODE_CONDITION = "condition";
    public static final String NODE_OUTPUT = "output";
    public static final String NODE_APPROVAL = "approval";
    /** 循环容器节点（内部子流程多轮执行） */
    public static final String NODE_LOOP = "loop";
    /** 并行容器节点（内部多分支并发执行后汇聚） */
    public static final String NODE_PARALLEL = "parallel";
    /** 子工作流节点：调用另一个已发布工作流（嵌套层数受限，防递归） */
    public static final String NODE_SUBFLOW = "subflow";
    public static final Set<String> NODE_TYPES = Set.of(
            NODE_START, NODE_KB, NODE_ONT, NODE_TOOL, NODE_LLM, NODE_CONDITION, NODE_OUTPUT, NODE_APPROVAL,
            NODE_LOOP, NODE_PARALLEL, NODE_SUBFLOW);

    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_ERROR = "ERROR";
    public static final String STATUS_SKIPPED = "SKIPPED";
    /** 整个运行等待人工审批 */
    public static final String STATUS_WAITING = "WAITING";
    /** 运行被审批驳回 */
    public static final String STATUS_REJECTED = "REJECTED";
    /** 审批通过 / 驳回决定 */
    public static final String DECISION_APPROVE = "APPROVE";
    public static final String DECISION_REJECT = "REJECT";

    public static final String SOURCE_PAGE = "PAGE";
    public static final String SOURCE_API = "API";
    public static final String SOURCE_AGENT = "AGENT";
    public static final String SOURCE_SUBFLOW = "SUBFLOW";

    public static final String LOGIC_AND = "AND";
    public static final String LOGIC_OR = "OR";
    /** 单节点失败后最多重试次数（受节点配置 retryCount 控制，0~3） */
    public static final int MAX_RETRY = 3;
    public static final int MAX_CONDITION_RULES = 10;

    public static final Set<String> OPERATORS = Set.of(
            "CONTAINS", "NOT_CONTAINS", "EQUALS", "NOT_EQUALS", "GT", "GTE", "LT", "LTE", "EMPTY", "NOT_EMPTY");

    private static final String ID_REGEX = "^[A-Za-z][A-Za-z0-9_]{0,39}$";
    private static final String BRANCH_KEY_REGEX = "^[A-Za-z][A-Za-z0-9_]{0,19}$";
    private static final int MAX_NODES = 60;
    private static final int MAX_EDGES = 120;
    private static final int MAX_QUESTION_CHARS = 2000;
    private static final int MAX_KB_CHUNK_CHARS = 1500;
    private static final int MAX_NODE_OUTPUT_CHARS = 4000;
    private static final int MAX_OUTPUT_NODE_LIMIT = 20;
    private static final int MAX_DOMAINS = 5;
    public static final int MAX_LOOP_ITERATIONS = 20;
    /** 容器节点最多嵌套层数（顶层容器为第 1 层） */
    public static final int MAX_SUBGRAPH_DEPTH = 2;
    public static final int MIN_PARALLEL_BRANCHES = 2;
    public static final int MAX_PARALLEL_BRANCHES = 4;
    /** 单次运行模型调用次数上限（防循环/并行把调用量放大） */
    public static final int MAX_MODEL_CALLS_PER_RUN = 100;
    /** 子工作流最多嵌套层数（顶层调用为第 1 层，第 3 层拒绝） */
    public static final int MAX_SUBFLOW_DEPTH = 2;
    /** 子工作流默认 / 最大超时（毫秒） */
    private static final int DEFAULT_SUBFLOW_TIMEOUT_MS = 60000;
    private static final int MAX_SUBFLOW_TIMEOUT_MS = 300000;
    /**
     * 子工作流调用栈（已激活的子工作流 id 链，用于防递归与深度控制）。
     * 用 InheritableThreadLocal 让线程池子线程继承同一个队列引用（childValue 默认返回父值），
     * 因为 subflow 在线程池里执行 doRun，子流程内再调 subflow 必须共享调用链；队列本身并发安全。
     */
    private static final InheritableThreadLocal<Deque<Long>> SUBFLOW_STACK = new InheritableThreadLocal<>() {
        @Override
        protected Deque<Long> initialValue() {
            return new java.util.concurrent.ConcurrentLinkedDeque<>();
        }
    };
    /** 断点重放记忆化的叶子节点类型（重放时复用结果，不重复调用模型 / 检索 / 工具） */
    private static final Set<String> MEMO_NODE_TYPES = Set.of(
            NODE_KB, NODE_ONT, NODE_TOOL, NODE_LLM, NODE_CONDITION, NODE_OUTPUT);
    private static final java.util.regex.Pattern VAR = java.util.regex.Pattern.compile(
            "\\{\\{\\s*([A-Za-z][A-Za-z0-9_]{0,39})((?:\\.[A-Za-z][A-Za-z0-9_]{0,39}){1,4})\\s*}}");

    private static final String DEFAULT_LLM_SYSTEM = """
            你是企业知识与业务数据智能助手。
            回答规则：
            1. 只依据提供的参考资料、本体知识与工具结果回答，不要编造；资料未覆盖时明确说明；
            2. 引用参考资料时在句末标注 [n]，编号与参考资料一一对应；
            3. 输出纯文本，不要使用 Markdown 标题、加粗（**）或代码块，分条用「1. 2.」或「- 」开头；
            4. 使用简体中文作答，结构清晰、简洁准确。
            """;

    private final KbService kbService;
    private final AgentContextService contextService;
    private final ToolService toolService;
    private final AiClient aiClient;
    private final AiModelService aiModelService;
    private final WorkflowRunMapper runMapper;
    private final WorkflowDefMapper defMapper;
    private final WorkflowApprovalMapper approvalMapper;
    private final TraceService traceService;
    private final ObjectMapper om;

    /** 并行容器节点专用有界线程池（不复用 SSE 的 streamExecutor） */
    private ExecutorService parallelExecutor;
    private int parallelThreadSeq = 0;

    @PostConstruct
    void initParallelExecutor() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                8, 16, 60L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64),
                r -> {
                    Thread t = new Thread(r, "wf-par-" + (++parallelThreadSeq));
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
        pool.allowCoreThreadTimeOut(true);
        this.parallelExecutor = pool;
    }

    @PreDestroy
    void shutdownParallelExecutor() {
        if (parallelExecutor != null) {
            parallelExecutor.shutdown();
        }
    }

    // ==================== 图解析 / 校验 ====================

    public WorkflowGraph parseGraph(String json) {
        WorkflowGraph g;
        if (!StringUtils.hasText(json)) {
            g = new WorkflowGraph();
        } else {
            try {
                g = om.readValue(json, WorkflowGraph.class);
            } catch (Exception e) {
                throw new BizException("工作流图 JSON 解析失败");
            }
            if (g == null) {
                g = new WorkflowGraph();
            }
        }
        if (g.getNodes() == null) {
            g.setNodes(new ArrayList<>());
        }
        if (g.getEdges() == null) {
            g.setEdges(new ArrayList<>());
        }
        // 去掉 id / type 为空的垃圾节点与引用不存在节点的连线，避免空数据报错难懂
        g.getNodes().removeIf(n -> n == null || !StringUtils.hasText(n.getId()));
        return g;
    }

    public void validateForSave(String graphJson) {
        WorkflowGraph g = parseGraph(graphJson);
        validateGraph(g, true);
    }

    public void validateGraph(WorkflowGraph g, boolean allowEmpty) {
        validateGraphInternal(g, allowEmpty, 0);
        int[] totals = graphTotals(g);
        if (totals[0] > MAX_NODES) {
            throw new BizException("节点数量不能超过 " + MAX_NODES + " 个（含循环/并行子流程）");
        }
        if (totals[1] > MAX_EDGES) {
            throw new BizException("连线数量不能超过 " + MAX_EDGES + " 条（含循环/并行子流程）");
        }
    }

    /**
     * 递归校验：depth=0 顶层（必须一个 start、从 start 可达）；depth>=1 容器子流程
     * （禁止 start / approval，至少一个 output，从子流程入口可达）。
     */
    private void validateGraphInternal(WorkflowGraph g, boolean allowEmpty, int depth) {
        boolean topLevel = depth == 0;
        List<WorkflowGraph.GraphNode> nodes = g.getNodes() == null ? List.of() : g.getNodes();
        List<WorkflowGraph.GraphEdge> edges = g.getEdges() == null ? List.of() : g.getEdges();
        if (nodes.isEmpty()) {
            if (allowEmpty) {
                return;
            }
            throw new BizException(topLevel ? "工作流还没有节点，请先添加节点" : "子流程不能为空，至少需要一个节点");
        }
        if (nodes.size() > MAX_NODES) {
            throw new BizException("节点数量不能超过 " + MAX_NODES + " 个");
        }
        if (edges.size() > MAX_EDGES) {
            throw new BizException("连线数量不能超过 " + MAX_EDGES + " 条");
        }
        String scope = topLevel ? "" : "子流程中";
        Map<String, WorkflowGraph.GraphNode> byId = new LinkedHashMap<>();
        for (WorkflowGraph.GraphNode n : nodes) {
            if (n == null || !StringUtils.hasText(n.getId())) {
                throw new BizException(scope + "存在缺少 id 的节点");
            }
            String id = n.getId().trim();
            if (!id.matches(ID_REGEX)) {
                throw new BizException(scope + "节点 id 不合法：" + id + "（字母开头，仅字母数字下划线，最多 40 位）");
            }
            if (!StringUtils.hasText(n.getType()) || !NODE_TYPES.contains(n.getType())) {
                throw new BizException("节点「" + displayName(n) + "」类型不支持：" + n.getType());
            }
            if (!topLevel) {
                if ("start".equals(id)) {
                    throw new BizException("子流程中不能使用 id 为 start 的节点");
                }
                if (NODE_START.equals(n.getType())) {
                    throw new BizException("子流程中不能包含开始节点");
                }
            }
            if (byId.put(id, n) != null) {
                throw new BizException("节点 id 重复：" + id);
            }
        }
        int startCount = 0;
        int outputCount = 0;
        for (WorkflowGraph.GraphNode n : nodes) {
            if (NODE_START.equals(n.getType())) {
                startCount++;
                if (!NODE_START.equals(n.getId())) {
                    throw new BizException("开始节点的 id 必须为 start");
                }
            }
            if (NODE_OUTPUT.equals(n.getType())) {
                outputCount++;
            }
        }
        if (topLevel) {
            if (startCount == 0) {
                throw new BizException("工作流必须包含一个开始节点");
            }
            if (startCount > 1) {
                throw new BizException("工作流只能包含一个开始节点");
            }
        }
        if (outputCount == 0) {
            throw new BizException(topLevel ? "工作流至少需要一个输出节点" : "子流程至少需要一个输出节点");
        }
        Set<String> edgeKeys = new HashSet<>();
        Map<String, Integer> indeg = new HashMap<>();
        for (WorkflowGraph.GraphNode n : nodes) {
            indeg.put(n.getId(), 0);
        }
        for (WorkflowGraph.GraphEdge e : edges) {
            if (e == null || !StringUtils.hasText(e.getSource()) || !StringUtils.hasText(e.getTarget())) {
                throw new BizException("存在缺少起点或终点的连线");
            }
            WorkflowGraph.GraphNode src = byId.get(e.getSource());
            WorkflowGraph.GraphNode dst = byId.get(e.getTarget());
            if (src == null || dst == null) {
                throw new BizException("连线引用了不存在的节点");
            }
            if (e.getSource().equals(e.getTarget())) {
                throw new BizException("节点「" + displayName(src) + "」不能连接到自身");
            }
            if (NODE_OUTPUT.equals(src.getType())) {
                throw new BizException("输出节点「" + displayName(src) + "」不能再连出");
            }
            if (NODE_START.equals(dst.getType())) {
                throw new BizException("开始节点不能作为连线终点");
            }
            if (NODE_CONDITION.equals(src.getType())) {
                String handle = normalizeHandle(e.getSourceHandle());
                if (!"true".equals(handle) && !"false".equals(handle)) {
                    throw new BizException("条件节点「" + displayName(src) + "」的出边必须标明「是」或「否」分支");
                }
                e.setSourceHandle(handle);
            } else {
                e.setSourceHandle(null);
            }
            String key = e.getSource() + "->" + e.getTarget() + "#" + (e.getSourceHandle() == null ? "" : e.getSourceHandle());
            if (!edgeKeys.add(key)) {
                throw new BizException("存在重复连线：" + displayName(src) + " → " + displayName(dst));
            }
            indeg.put(e.getTarget(), indeg.getOrDefault(e.getTarget(), 0) + 1);
        }
        List<String> order = topoOrder(g);
        if (order == null) {
            throw new BizException(topLevel ? "工作流存在循环连线，请检查连线方向" : "子流程存在循环连线，请检查连线方向");
        }
        // 可达性：顶层从 start 出发；子流程从所有无入边节点出发
        Map<String, List<String>> adj = new HashMap<>();
        for (WorkflowGraph.GraphEdge e : edges) {
            adj.computeIfAbsent(e.getSource(), k -> new ArrayList<>()).add(e.getTarget());
        }
        Set<String> reach = new HashSet<>();
        Deque<String> q = new ArrayDeque<>();
        if (topLevel) {
            q.add(NODE_START);
            reach.add(NODE_START);
        } else {
            for (WorkflowGraph.GraphNode n : nodes) {
                if (indeg.getOrDefault(n.getId(), 0) == 0) {
                    q.add(n.getId());
                    reach.add(n.getId());
                }
            }
            if (reach.isEmpty()) {
                throw new BizException("子流程缺少入口节点（所有节点都有上游连线）");
            }
        }
        while (!q.isEmpty()) {
            String cur = q.poll();
            for (String nx : adj.getOrDefault(cur, List.of())) {
                if (reach.add(nx)) {
                    q.add(nx);
                }
            }
        }
        for (WorkflowGraph.GraphNode n : nodes) {
            if (!reach.contains(n.getId())) {
                throw new BizException("节点「" + displayName(n) + "」没有连接到" + (topLevel ? "开始节点" : "子流程入口"));
            }
        }
        for (WorkflowGraph.GraphNode n : nodes) {
            validateNodeConfig(n, depth);
        }
    }

    /** 含嵌套子流程的节点 / 连线总数（校验容器嵌套层数之后调用，递归深度受 MAX_SUBGRAPH_DEPTH 约束） */
    private int[] graphTotals(WorkflowGraph g) {
        int nodeCount = g.getNodes() == null ? 0 : g.getNodes().size();
        int edgeCount = g.getEdges() == null ? 0 : g.getEdges().size();
        if (g.getNodes() == null) {
            return new int[]{0, 0};
        }
        for (WorkflowGraph.GraphNode n : g.getNodes()) {
            if (n == null) {
                continue;
            }
            Map<String, Object> cfg = cfg(n);
            if (NODE_LOOP.equals(n.getType())) {
                WorkflowGraph sub = subGraphOrNull(cfg.get("subGraph"));
                if (sub != null) {
                    int[] t = graphTotals(sub);
                    nodeCount += t[0];
                    edgeCount += t[1];
                }
            } else if (NODE_PARALLEL.equals(n.getType())) {
                Object raw = cfg.get("branches");
                if (raw instanceof Collection<?> c) {
                    for (Object item : c) {
                        if (item instanceof Map<?, ?> m) {
                            WorkflowGraph sub = subGraphOrNull(mapOf(m).get("subGraph"));
                            if (sub != null) {
                                int[] t = graphTotals(sub);
                                nodeCount += t[0];
                                edgeCount += t[1];
                            }
                        }
                    }
                }
            }
        }
        return new int[]{nodeCount, edgeCount};
    }

    private WorkflowGraph subGraphOrNull(Object raw) {
        if (!(raw instanceof Map<?, ?>)) {
            return null;
        }
        try {
            WorkflowGraph sub = om.convertValue(raw, WorkflowGraph.class);
            if (sub == null) {
                return null;
            }
            if (sub.getNodes() == null) {
                sub.setNodes(new ArrayList<>());
            }
            if (sub.getEdges() == null) {
                sub.setEdges(new ArrayList<>());
            }
            sub.getNodes().removeIf(x -> x == null || !StringUtils.hasText(x.getId()));
            return sub;
        } catch (Exception e) {
            return null;
        }
    }

    private void validateNodeConfig(WorkflowGraph.GraphNode n, int depth) {
        Map<String, Object> cfg = cfg(n);
        switch (n.getType()) {
            case NODE_KB -> {
                if (parseLongList(cfg.get("kbIds")).isEmpty()) {
                    throw new BizException("知识库检索节点「" + displayName(n) + "」未选择知识库");
                }
            }
            case NODE_ONT -> {
                if (parseLongList(cfg.get("domainIds")).isEmpty()) {
                    throw new BizException("本体检索节点「" + displayName(n) + "」未选择本体域");
                }
            }
            case NODE_TOOL -> {
                if (parseLong(cfg.get("toolId")) == null) {
                    throw new BizException("工具节点「" + displayName(n) + "」未选择工具");
                }
            }
            case NODE_CONDITION -> validateRuleSet("条件节点「" + displayName(n) + "」", cfg);
            case NODE_LOOP -> validateLoopConfig(n, cfg, depth);
            case NODE_PARALLEL -> validateParallelConfig(n, cfg, depth);
            case NODE_SUBFLOW -> validateSubflowConfig(n, cfg);
            default -> {
            }
        }
    }

    private void validateRuleSet(String prefix, Map<String, Object> holder) {
        parseLogic(holder.get("logic"));
        List<Map<String, Object>> rules = conditionRules(holder);
        if (rules.isEmpty()) {
            throw new BizException(prefix + "未配置判断条件");
        }
        if (rules.size() > MAX_CONDITION_RULES) {
            throw new BizException(prefix + "最多配置 " + MAX_CONDITION_RULES + " 条条件");
        }
        for (int i = 0; i < rules.size(); i++) {
            Map<String, Object> r = rules.get(i);
            String rp = prefix + "第 " + (i + 1) + " 条条件";
            if (!StringUtils.hasText(str(r.get("left")))) {
                throw new BizException(rp + "未配置判断值");
            }
            String op = operatorOf(r.get("operator"));
            if (!OPERATORS.contains(op)) {
                throw new BizException(rp + "的运算符不支持：" + op);
            }
        }
    }

    private void requireContainerDepth(WorkflowGraph.GraphNode n, int depth) {
        if (depth >= MAX_SUBGRAPH_DEPTH) {
            throw new BizException("容器节点「" + displayName(n) + "」最多嵌套 " + MAX_SUBGRAPH_DEPTH + " 层");
        }
    }

    private void validateLoopConfig(WorkflowGraph.GraphNode n, Map<String, Object> cfg, int depth) {
        requireContainerDepth(n, depth);
        String mode = str(cfg.get("mode"), "COUNT").trim().toUpperCase(Locale.ROOT);
        switch (mode) {
            case "COUNT" -> {
                Long c = parseLong(cfg.get("count"));
                if (c == null || c < 1 || c > MAX_LOOP_ITERATIONS) {
                    throw new BizException("循环节点「" + displayName(n) + "」的循环次数需为 1~" + MAX_LOOP_ITERATIONS);
                }
            }
            case "FOR_EACH" -> {
                if (!StringUtils.hasText(str(cfg.get("items")))) {
                    throw new BizException("循环节点「" + displayName(n) + "」未配置迭代项（items）");
                }
            }
            case "CONDITION" -> {
                Map<String, Object> br = mapOf(cfg.get("breakRules"));
                if (conditionRules(br).isEmpty()) {
                    throw new BizException("循环节点「" + displayName(n) + "」在 CONDITION 模式下需配置退出条件（breakRules）");
                }
            }
            default -> throw new BizException("循环节点「" + displayName(n) + "」的模式不支持：" + mode
                    + "（仅支持 COUNT / FOR_EACH / CONDITION）");
        }
        Long maxRaw = parseLong(cfg.get("maxIterations"));
        if (maxRaw != null && (maxRaw < 1 || maxRaw > MAX_LOOP_ITERATIONS)) {
            throw new BizException("循环节点「" + displayName(n) + "」的最大迭代次数需为 1~" + MAX_LOOP_ITERATIONS);
        }
        String collect = str(cfg.get("collect"), "append").trim().toLowerCase(Locale.ROOT);
        if (!"append".equals(collect) && !"last".equals(collect)) {
            throw new BizException("循环节点「" + displayName(n) + "」的结果收集方式不支持：" + collect + "（仅支持 append / last）");
        }
        Map<String, Object> br = mapOf(cfg.get("breakRules"));
        if (!br.isEmpty() && !conditionRules(br).isEmpty()) {
            validateRuleSet("循环节点「" + displayName(n) + "」的退出条件", br);
        } else if (!br.isEmpty()) {
            throw new BizException("循环节点「" + displayName(n) + "」的退出条件（breakRules）未配置 rules");
        }
        WorkflowGraph sub = requireSubGraph(n, cfg, "循环节点「" + displayName(n) + "」");
        validateGraphInternal(sub, false, depth + 1);
    }

    private void validateParallelConfig(WorkflowGraph.GraphNode n, Map<String, Object> cfg, int depth) {
        requireContainerDepth(n, depth);
        Object rawBranches = cfg.get("branches");
        if (!(rawBranches instanceof Collection<?> bc) || bc.isEmpty()) {
            throw new BizException("并行节点「" + displayName(n) + "」未配置分支（branches）");
        }
        if (bc.size() < MIN_PARALLEL_BRANCHES || bc.size() > MAX_PARALLEL_BRANCHES) {
            throw new BizException("并行节点「" + displayName(n) + "」的分支数量需为 "
                    + MIN_PARALLEL_BRANCHES + "~" + MAX_PARALLEL_BRANCHES + " 个");
        }
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < bc.size(); i++) {
            Object item = new ArrayList<>(bc).get(i);
            if (!(item instanceof Map<?, ?>)) {
                throw new BizException("并行节点「" + displayName(n) + "」第 " + (i + 1) + " 个分支配置格式错误");
            }
            Map<String, Object> b = mapOf(item);
            String key = str(b.get("key")).trim();
            if (!key.matches(BRANCH_KEY_REGEX)) {
                throw new BizException("并行节点「" + displayName(n) + "」第 " + (i + 1)
                        + " 个分支的 key 不合法（字母开头，仅字母数字下划线，最多 20 位）");
            }
            if (!keys.add(key)) {
                throw new BizException("并行节点「" + displayName(n) + "」分支 key 重复：" + key);
            }
            WorkflowGraph sub = requireSubGraph(n, b, "并行节点「" + displayName(n) + "」分支「" + key + "」");
            validateGraphInternal(sub, false, depth + 1);
        }
        String join = str(cfg.get("join"), "ALL").trim().toUpperCase(Locale.ROOT);
        if (!"ALL".equals(join) && !"ANY".equals(join) && !"N_OF_M".equals(join)) {
            throw new BizException("并行节点「" + displayName(n) + "」的汇聚方式不支持：" + join + "（仅支持 ALL / ANY / N_OF_M）");
        }
        if ("N_OF_M".equals(join)) {
            Long k = parseLong(cfg.get("nOfM"));
            if (k == null || k < 1 || k > bc.size()) {
                throw new BizException("并行节点「" + displayName(n) + "」的 N_OF_M 需配置 1~" + bc.size() + " 的 nOfM");
            }
        }
        String failMode = str(cfg.get("failMode"), "FAIL_FAST").trim().toUpperCase(Locale.ROOT);
        if (!"FAIL_FAST".equals(failMode) && !"COLLECT".equals(failMode)) {
            throw new BizException("并行节点「" + displayName(n) + "」的失败策略不支持：" + failMode + "（仅支持 FAIL_FAST / COLLECT）");
        }
        Long timeout = parseLong(cfg.get("timeoutMs"));
        if (timeout != null && (timeout < 1000 || timeout > 300000)) {
            throw new BizException("并行节点「" + displayName(n) + "」的超时时间需在 1000~300000 毫秒之间");
        }
    }

    /** 子工作流节点配置：必须选择目标工作流；超时 1000~300000ms；输入映射为 {目标参数名: 模板字符串} */
    private void validateSubflowConfig(WorkflowGraph.GraphNode n, Map<String, Object> cfg) {
        String who = "子工作流节点「" + displayName(n) + "」";
        if (parseLong(cfg.get("workflowId")) == null) {
            throw new BizException(who + "未选择目标工作流");
        }
        Long timeout = parseLong(cfg.get("timeoutMs"));
        if (timeout != null && (timeout < 1000 || timeout > MAX_SUBFLOW_TIMEOUT_MS)) {
            throw new BizException(who + "的超时时间需在 1000~" + MAX_SUBFLOW_TIMEOUT_MS + " 毫秒之间");
        }
        Object rawMap = cfg.get("inputMapping");
        if (rawMap != null && !(rawMap instanceof Map<?, ?>)) {
            throw new BizException(who + "的输入映射格式错误（应为 {参数名: 模板}）");
        }
    }

    private WorkflowGraph requireSubGraph(WorkflowGraph.GraphNode n, Map<String, Object> holder, String label) {
        Object raw = holder.get("subGraph");
        if (!(raw instanceof Map<?, ?>)) {
            throw new BizException(label + "未配置子流程（subGraph）");
        }
        WorkflowGraph sub;
        try {
            sub = om.convertValue(raw, WorkflowGraph.class);
        } catch (Exception e) {
            throw new BizException(label + "的子流程配置解析失败：" + e.getMessage());
        }
        if (sub == null) {
            throw new BizException(label + "未配置子流程（subGraph）");
        }
        if (sub.getNodes() == null) {
            sub.setNodes(new ArrayList<>());
        }
        if (sub.getEdges() == null) {
            sub.setEdges(new ArrayList<>());
        }
        sub.getNodes().removeIf(x -> x == null || !StringUtils.hasText(x.getId()));
        if (sub.getNodes().isEmpty()) {
            throw new BizException(label + "的子流程不能为空");
        }
        for (WorkflowGraph.GraphNode x : sub.getNodes()) {
            if (n != null && n.getId() != null && n.getId().equals(x.getId())) {
                throw new BizException(label + "的子流程中不能使用与父节点相同的节点 id：" + n.getId());
            }
        }
        return sub;
    }

    /** Kahn 拓扑排序（保持节点数组顺序）；有环返回 null */
    private List<String> topoOrder(WorkflowGraph g) {
        Map<String, Integer> indeg = new LinkedHashMap<>();
        Map<String, List<String>> adj = new HashMap<>();
        for (WorkflowGraph.GraphNode n : g.getNodes()) {
            indeg.put(n.getId(), 0);
        }
        for (WorkflowGraph.GraphEdge e : g.getEdges()) {
            if (!indeg.containsKey(e.getSource()) || !indeg.containsKey(e.getTarget())) {
                continue;
            }
            adj.computeIfAbsent(e.getSource(), k -> new ArrayList<>()).add(e.getTarget());
            indeg.put(e.getTarget(), indeg.get(e.getTarget()) + 1);
        }
        Deque<String> q = new ArrayDeque<>();
        for (Map.Entry<String, Integer> en : indeg.entrySet()) {
            if (en.getValue() == 0) {
                q.add(en.getKey());
            }
        }
        List<String> order = new ArrayList<>();
        while (!q.isEmpty()) {
            String cur = q.poll();
            order.add(cur);
            for (String nx : adj.getOrDefault(cur, List.of())) {
                int d = indeg.get(nx) - 1;
                indeg.put(nx, d);
                if (d == 0) {
                    q.add(nx);
                }
            }
        }
        return order.size() == indeg.size() ? order : null;
    }

    // ==================== 运行 ====================

    public WorkflowRunVO run(WorkflowDef wf, WorkflowRunReq req, String source) {
        SUBFLOW_STACK.get().clear();
        TraceContext.Ctx ctx = TraceContext.begin(TraceContext.SCENE_WORKFLOW,
                wf == null ? null : wf.getId(), wf == null ? null : wf.getName(),
                req == null ? null : req.getQuestion());
        try {
            WorkflowRunVO vo = doRun(wf, req, source);
            if (vo != null) {
                ctx.setAnswerPreview(vo.getOutputText());
            }
            return vo;
        } catch (Exception e) {
            ctx.markError(e.getMessage());
            throw e;
        } finally {
            SUBFLOW_STACK.get().clear();
            traceService.finish(ctx);
        }
    }

    private WorkflowRunVO doRun(WorkflowDef wf, WorkflowRunReq req, String source) {
        LoginUser cur = UserContext.require();
        long t0 = System.currentTimeMillis();
        WorkflowGraph g = parseGraph(wf.getGraphJson());
        validateGraph(g, false);

        String question = req == null || req.getQuestion() == null ? "" : req.getQuestion().trim();
        if (question.length() > MAX_QUESTION_CHARS) {
            throw new BizException("问题不能超过 " + MAX_QUESTION_CHARS + " 字");
        }
        Map<String, Object> inputs = req == null || req.getInputs() == null ? Map.of() : req.getInputs();
        if (question.isEmpty() && inputs.isEmpty()) {
            throw new BizException("请输入要运行的问题");
        }

        Map<String, WorkflowGraph.GraphNode> nodeMap = new LinkedHashMap<>();
        for (WorkflowGraph.GraphNode n : g.getNodes()) {
            nodeMap.put(n.getId(), n);
        }
        List<String> order = topoOrder(g);

        ExecState st = new ExecState();
        Map<String, Object> startOut = buildStartOut(question, inputs);
        st.ctx.put(NODE_START, startOut);

        Map<String, Object> inputMap = buildInputMap(question, inputs);
        try {
            ExecOutcome oc = executeNodes(wf, g, nodeMap, order, st, question, 0, cur.getUserId());
            WorkflowRun r = newRun(wf, cur, source, inputMap, st);
            r.setStatus(oc.runError == null ? STATUS_SUCCESS : STATUS_ERROR);
            r.setOutputText(oc.outputText());
            r.setErrorMsg(limitText(oc.runError, 1000));
            r.setDurationMs((int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - t0));
            runMapper.insert(r);
            return toRunVO(runMapper.get(r.getId()));
        } catch (SuspendSignal ss) {
            // 暂停（顶层或容器子流程内审批）：落 WAITING 运行 + 断点快照 + 审批任务
            WorkflowRun r = newRun(wf, cur, source, inputMap, st);
            r.setStatus(STATUS_WAITING);
            r.setCurrentNode(ss.node.getId());
            r.setResumeJson(snapshot(st, question, inputs, source, cur.getUserId(), t0, ss));
            r.setDurationMs((int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - t0));
            r.setErrorMsg(null);
            runMapper.insert(r);
            createApprovalTask(r, ss.node);
            return toRunVO(runMapper.get(r.getId()));
        } catch (RejectSignal rs) {
            WorkflowRun r = newRun(wf, cur, source, inputMap, st);
            r.setStatus(STATUS_REJECTED);
            r.setOutputText("");
            r.setErrorMsg(limitText(rs.getMessage(), 1000));
            r.setDurationMs((int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - t0));
            runMapper.insert(r);
            return toRunVO(runMapper.get(r.getId()));
        }
    }

    /** 构建 start 节点输出 */
    private Map<String, Object> buildStartOut(String question, Map<String, Object> inputs) {
        Map<String, Object> startOut = new LinkedHashMap<>();
        startOut.put("question", question);
        for (Map.Entry<String, Object> en : inputs.entrySet()) {
            if (en.getKey() != null && en.getValue() != null && !"question".equals(en.getKey())) {
                startOut.put(en.getKey(), en.getValue());
            }
        }
        startOut.put("input", new LinkedHashMap<>(startOut));
        return startOut;
    }

    private Map<String, Object> buildInputMap(String question, Map<String, Object> inputs) {
        Map<String, Object> inputMap = new LinkedHashMap<>();
        inputMap.put("question", question);
        if (!inputs.isEmpty()) {
            inputMap.put("inputs", inputs);
        }
        return inputMap;
    }

    private WorkflowRun newRun(WorkflowDef wf, LoginUser cur, String source,
                               Map<String, Object> inputMap, ExecState st) {
        WorkflowRun r = new WorkflowRun();
        r.setWorkflowId(wf.getId());
        r.setWorkflowName(wf.getName());
        r.setUserId(cur.getUserId());
        r.setSubmitterId(cur.getUserId());
        r.setOrgId(wf.getOrgId());
        r.setSource(source);
        try {
            r.setInputJson(om.writeValueAsString(inputMap));
            r.setNodeRunsJson(om.writeValueAsString(new ArrayList<>(st.runs.values())));
        } catch (Exception e) {
            log.warn("serialize workflow run failed: {}", e.toString());
            r.setNodeRunsJson("[]");
        }
        r.setPromptTokens(st.promptTokens);
        r.setCompletionTokens(st.completionTokens);
        return r;
    }

    /**
     * 从 fromIndex 开始按拓扑序执行；遇到审批节点且未决则返回暂停（pausedNode 非空）。
     * 复用同一个方法实现首次运行与审批后续跑，保证节点执行逻辑只有一份。
     */
    private ExecOutcome executeNodes(WorkflowDef wf, WorkflowGraph g,
                                     Map<String, WorkflowGraph.GraphNode> nodeMap, List<String> order,
                                     ExecState st, String question, int fromIndex, Long submitterId) {
        String runError = null;
        for (int i = fromIndex; i < order.size(); i++) {
            String nid = order.get(i);
            WorkflowGraph.GraphNode n = nodeMap.get(nid);
            if (NODE_START.equals(n.getType())) {
                if (!st.runs.containsKey(nid)) {
                    NodeRunVO sn = newNodeRun(n, STATUS_SUCCESS);
                    sn.setDurationMs(0);
                    sn.setAttempts(1);
                    sn.setSummary(question.isEmpty() ? "输入参数：" + abbreviate(String.valueOf(st.ctx.get(NODE_START)), 60)
                            : "输入问题：" + abbreviate(question, 60));
                    sn.setOutputText(question.isEmpty() ? abbreviate(String.valueOf(st.ctx.get(NODE_START)), MAX_NODE_OUTPUT_CHARS) : question);
                    st.runs.put(nid, sn);
                }
                continue;
            }
            String path = st.pathPrefix + nid;
            // 断点重放：此前已执行成功的节点直接复用结果（不重复调用模型 / 检索 / 工具）
            if (applyMemoHit(n, path, st)) {
                continue;
            }
            if (st.runs.containsKey(nid) && STATUS_SUCCESS.equals(st.runs.get(nid).getStatus())) {
                // 续跑：已成功执行的节点跳过
                continue;
            }
            if (!isActive(n, g, nodeMap, st)) {
                NodeRunVO sk = newNodeRun(n, STATUS_SKIPPED);
                sk.setDurationMs(0);
                sk.setSummary("未命中分支，未执行");
                st.runs.put(nid, sk);
                continue;
            }
            // 审批节点：已决策则应用结果（通过继续 / 驳回抛终止信号）；未决策则抛暂停信号
            if (NODE_APPROVAL.equals(n.getType())) {
                handleApproval(n, path, st);
                continue;
            }
            int retryCount = clampInt(cfg(n).get("retryCount"), 0, 0, MAX_RETRY);
            long ns = System.currentTimeMillis();
            int pt0 = st.promptTokens;
            int ct0 = st.completionTokens;
            int attempts = 0;
            NodeResult nr = null;
            String failMsg = null;
            List<NodeRunVO> failChildren = null;
            Integer failIterations = null;
            while (true) {
                attempts++;
                failChildren = null;
                failIterations = null;
                TraceContext.Span sp = TraceContext.span("WORKFLOW_NODE",
                        displayName(n) + " · 第 " + attempts + " 次");
                try {
                    nr = execNode(n, g, order, st, question, wf);
                    failMsg = null;
                    sp.detail(Map.of("nodeId", n.getId(), "type", n.getType(), "attempt", attempts));
                    break;
                } catch (InterruptSignal sig) {
                    // 容器子流程内审批暂停 / 驳回：包装当前容器的 WAITING/ERROR 明细后继续向上传递
                    wrapContainerSignal(n, ns, path, st, sig);
                    throw sig;
                } catch (BizException e) {
                    failMsg = e.getMessage();
                    if (e instanceof ContainerFailure cf) {
                        failChildren = cf.children;
                        failIterations = cf.iterations;
                    }
                    sp.error(failMsg);
                } catch (Exception e) {
                    log.warn("workflow node {} ({}:{}) failed on attempt {}: {}", nid, wf.getCode(), wf.getId(), attempts, e.toString());
                    failMsg = "执行异常：" + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " " + e.getMessage());
                    sp.error(failMsg);
                } finally {
                    sp.close();
                }
                if (attempts > retryCount) {
                    break;
                }
                try {
                    Thread.sleep(Math.min(400, 50L * attempts));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                log.info("workflow node {} retry {}/{} ({}:{})", nid, attempts, retryCount, wf.getCode(), wf.getId());
            }
            int durMs = (int) Math.min(Integer.MAX_VALUE,
                    baseMs(st, path) + Math.max(0, System.currentTimeMillis() - ns));
            if (failMsg == null && nr != null) {
                NodeRunVO v = newNodeRun(n, STATUS_SUCCESS);
                v.setDurationMs(durMs);
                v.setAttempts(attempts);
                if (nr.children() != null) {
                    v.setChildren(nr.children());
                }
                if (nr.iterations() != null) {
                    v.setIterations(nr.iterations());
                }
                String summary = nr.summary() == null ? "" : nr.summary();
                if (attempts > 1) {
                    summary = (summary.isEmpty() ? "" : summary + "；") + "重试 " + (attempts - 1) + " 次后成功";
                }
                if (!nr.missing().isEmpty()) {
                    summary = (summary.isEmpty() ? "" : summary + "；")
                            + "未解析变量：" + String.join("、", nr.missing());
                }
                v.setSummary(summary);
                v.setOutputText(limitText(nr.outputText(), MAX_NODE_OUTPUT_CHARS));
                st.runs.put(nid, v);
                st.ctx.put(nid, nr.out());
                if (NODE_OUTPUT.equals(n.getType())) {
                    st.outputs.add(nr.outputText() == null ? "" : nr.outputText());
                }
                memoize(st, n, path, v, nr, st.promptTokens - pt0, st.completionTokens - ct0);
            } else {
                String msg = failMsg == null ? "未知错误" : failMsg;
                runError = "节点「" + displayName(n) + "」：" + msg;
                NodeRunVO ev = newNodeRun(n, STATUS_ERROR, msg, durMs);
                ev.setAttempts(attempts);
                ev.setChildren(failChildren);
                ev.setIterations(failIterations);
                ev.setSummary("执行失败" + (attempts > 1 ? "（重试 " + (attempts - 1) + " 次后仍失败）" : "")
                        + "：" + abbreviate(msg, 80));
                st.runs.put(nid, ev);
                break;
            }
        }

        String outputText = finishSkipped(order, nodeMap, st, runError);
        return ExecOutcome.done(outputText, runError);
    }

    // ==================== 断点重放（容器内审批续跑） ====================

    private static boolean isMemoType(WorkflowGraph.GraphNode n) {
        return n != null && MEMO_NODE_TYPES.contains(n.getType());
    }

    /** 重放命中：复用记忆中的执行结果 / 层级输出（含旧版快照转换的容器级记忆） */
    private boolean applyMemoHit(WorkflowGraph.GraphNode n, String path, ExecState st) {
        if (st.memo == null) {
            return false;
        }
        MemoEntry e = st.memo.entries.get(path);
        if (e == null || e.run == null || !STATUS_SUCCESS.equals(e.run.getStatus())) {
            return false;
        }
        st.runs.put(n.getId(), e.run);
        if (e.out != null) {
            st.ctx.put(n.getId(), e.out);
        }
        st.promptTokens += Math.max(0, e.promptTokens);
        st.completionTokens += Math.max(0, e.completionTokens);
        if (NODE_OUTPUT.equals(n.getType())) {
            st.outputs.add(e.outputText == null ? "" : e.outputText);
        }
        return true;
    }

    private void memoize(ExecState st, WorkflowGraph.GraphNode n, String path, NodeRunVO run,
                         NodeResult nr, int promptDelta, int completionDelta) {
        if (!isMemoType(n) || st.memo == null) {
            return;
        }
        MemoEntry e = new MemoEntry();
        e.path = path;
        e.nodeId = n.getId();
        e.type = n.getType();
        e.label = displayName(n);
        e.run = run;
        e.out = nr.out();
        e.outputText = nr.outputText();
        e.promptTokens = Math.max(0, promptDelta);
        e.completionTokens = Math.max(0, completionDelta);
        st.memo.entries.put(path, e);
    }

    /** 审批节点：未决策抛 SuspendSignal；已批准直接产出审批结果；已驳回抛 RejectSignal */
    private void handleApproval(WorkflowGraph.GraphNode n, String path, ExecState st) {
        ApprovalDecision d = st.memo == null ? null : st.memo.decisions.get(path);
        if (d == null) {
            NodeRunVO av = newNodeRun(n, STATUS_WAITING);
            av.setDurationMs(0);
            av.setSummary("等待审批：" + str(cfg(n).get("description"), "请确认后继续"));
            st.runs.put(n.getId(), av);
            throw new SuspendSignal(path, n, av);
        }
        NodeRunVO ar = newNodeRun(n, STATUS_SUCCESS);
        ar.setAttempts(1);
        long waitMs = d.decidedAt > d.requestedAt && d.requestedAt > 0 ? d.decidedAt - d.requestedAt : 0;
        ar.setDurationMs((int) Math.min(Integer.MAX_VALUE, waitMs));
        Map<String, Object> approvalOut = new LinkedHashMap<>();
        approvalOut.put("decision", d.decision);
        approvalOut.put("comment", d.comment == null ? "" : d.comment);
        approvalOut.put("approver", d.approverName == null ? "" : d.approverName);
        approvalOut.put("text", DECISION_REJECT.equals(d.decision) ? "审批驳回" : "审批通过");
        st.ctx.put(n.getId(), approvalOut);
        String comment = d.comment == null ? "" : d.comment;
        if (DECISION_REJECT.equals(d.decision)) {
            String msg = "审批驳回" + (StringUtils.hasText(comment) ? "：" + comment : "");
            ar.setStatus(STATUS_ERROR);
            ar.setError(msg);
            ar.setSummary("审批驳回：" + abbreviate(StringUtils.hasText(comment) ? comment : "无意见", 80));
            st.runs.put(n.getId(), ar);
            RejectSignal rs = new RejectSignal(path, n, "审批节点「" + displayName(n) + "」被驳回"
                    + (StringUtils.hasText(comment) ? "：" + comment : ""));
            rs.pendingRun = ar;
            throw rs;
        }
        ar.setSummary("审批通过（" + (StringUtils.hasText(d.approverName) ? d.approverName : "未知") + "）"
                + (StringUtils.hasText(comment) ? "：" + abbreviate(comment, 60) : ""));
        ar.setOutputText(String.valueOf(approvalOut.get("text")));
        st.runs.put(n.getId(), ar);
    }

    /** 容器节点遇到子流程内审批暂停 / 驳回：记录容器耗时并包装为 WAITING / ERROR 节点明细 */
    private void wrapContainerSignal(WorkflowGraph.GraphNode n, long ns, String path,
                                     ExecState st, InterruptSignal sig) {
        long used = Math.max(0, System.currentTimeMillis() - ns);
        sig.elapsed.merge(path, used, Long::sum);
        int dur = (int) Math.min(Integer.MAX_VALUE, baseMs(st, path) + used);
        NodeRunVO cv;
        if (sig instanceof RejectSignal rs) {
            String msg = rs.getMessage() == null ? "审批驳回" : rs.getMessage();
            cv = newNodeRun(n, STATUS_ERROR, msg, dur);
            cv.setAttempts(1);
            cv.setSummary("执行失败：" + abbreviate(msg, 80));
        } else {
            cv = newNodeRun(n, STATUS_WAITING);
            cv.setAttempts(1);
            cv.setDurationMs(dur);
            String pend = sig.pendingRun == null ? "" : sig.pendingRun.getLabel();
            cv.setSummary("等待子流程内人工审批" + (StringUtils.hasText(pend) ? "：" + abbreviate(pend, 40) : ""));
        }
        cv.setChildren(sig.pendingRun == null ? null : List.of(sig.pendingRun));
        st.runs.put(n.getId(), cv);
        sig.pendingRun = cv;
    }

    private long baseMs(ExecState st, String frameKey) {
        if (st == null || st.elapsedBase == null || frameKey == null) {
            return 0L;
        }
        Long v = st.elapsedBase.get(frameKey);
        return v == null ? 0L : Math.max(0L, v);
    }

    /** 补齐未执行节点为 SKIPPED，返回最终输出文本 */
    private String finishSkipped(List<String> order, Map<String, WorkflowGraph.GraphNode> nodeMap,
                                 ExecState st, String runError) {
        String outputText = String.join("\n\n", st.outputs);
        if (runError == null && st.outputs.isEmpty()) {
            runError = "流程执行完成，但未到达任何输出节点（请检查条件分支与输出节点的连线）";
        }
        for (String nid : order) {
            if (!st.runs.containsKey(nid)) {
                NodeRunVO sk = newNodeRun(nodeMap.get(nid), STATUS_SKIPPED);
                sk.setDurationMs(0);
                sk.setSummary(runError == null ? "未执行" : "上游节点失败或流程已终止，未执行");
                st.runs.put(nid, sk);
            }
        }
        if (runError != null) {
            outputText = st.outputs.isEmpty() ? "" : outputText;
        }
        return outputText;
    }

    /** 序列化执行上下文为断点快照（含已执行节点记忆 + 审批决定，支持容器子流程内审批） */
    private String snapshot(ExecState st, String question, Map<String, Object> inputs, String source,
                            Long submitterId, long t0, InterruptSignal sig) {
        ResumeSnapshot snap = new ResumeSnapshot();
        snap.question = question;
        snap.inputs = inputs == null ? new LinkedHashMap<>() : new LinkedHashMap<>(inputs);
        snap.source = source;
        snap.submitterId = submitterId;
        snap.t0 = t0;
        snap.modelCalls = st.modelCalls.get();
        snap.memo = new LinkedHashMap<>(st.memo.entries);
        snap.decisions = new LinkedHashMap<>(st.memo.decisions);
        snap.pausedPath = sig.path;
        snap.pausedNode = sig.node == null ? null : sig.node.getId();
        snap.pausedRequestedAt = sig.requestedAt;
        snap.elapsed = new LinkedHashMap<>();
        if (st.elapsedBase != null) {
            snap.elapsed.putAll(st.elapsedBase);
        }
        for (Map.Entry<String, Long> en : sig.elapsed.entrySet()) {
            snap.elapsed.merge(en.getKey(), en.getValue() == null ? 0L : en.getValue(), Long::sum);
        }
        try {
            return om.writeValueAsString(snap);
        } catch (Exception e) {
            throw new BizException("保存审批断点失败：" + e.getMessage());
        }
    }

    private void createApprovalTask(WorkflowRun r, WorkflowGraph.GraphNode node) {
        String role = roleOf(node);
        WorkflowApproval a = new WorkflowApproval();
        a.setRunId(r.getId());
        a.setWorkflowId(r.getWorkflowId());
        a.setNodeId(node.getId());
        a.setNodeLabel(node.getLabel());
        a.setRoleCode(role);
        a.setStatus("PENDING");
        approvalMapper.insert(a);
    }

    /** 审批角色：节点 config.roleCode，缺省 ORG_ADMIN */
    private String roleOf(WorkflowGraph.GraphNode n) {
        String role = str(cfg(n).get("roleCode"), "ORG_ADMIN").trim().toUpperCase();
        return role.isEmpty() ? "ORG_ADMIN" : role;
    }

    /**
     * 审批后续跑：恢复断点（支持顶层 / 容器子流程内审批）→ 记录审批决定 → 重放到断点处继续执行。
     * 通过：继续执行（可再次暂停于后续审批 / 同一或其它容器内的审批）；
     * 驳回：运行置 REJECTED 终止，未执行节点标记 SKIPPED。
     * @param decision APPROVE / REJECT
     */
    @Transactional
    public WorkflowRunVO resume(WorkflowDef wf, WorkflowRun run, WorkflowApproval approval,
                                String decision, String comment, LoginUser approver) {
        ResumeSnapshot snap = readSnapshot(run.getResumeJson());
        WorkflowGraph g = parseGraph(wf.getGraphJson());
        validateGraph(g, false);
        Map<String, WorkflowGraph.GraphNode> nodeMap = new LinkedHashMap<>();
        for (WorkflowGraph.GraphNode n : g.getNodes()) {
            nodeMap.put(n.getId(), n);
        }
        List<String> order = topoOrder(g);
        String pausedNode = run.getCurrentNode();
        if (!StringUtils.hasText(pausedNode)) {
            throw new BizException("断点节点不在当前工作流中，工作流可能已被修改");
        }
        if (snap.memo == null) {
            // 旧版断点（仅有顶层 ctx/runs）：转换为重放格式
            convertLegacySnapshot(snap, nodeMap, pausedNode);
        }
        String path = StringUtils.hasText(snap.pausedPath) ? snap.pausedPath : pausedNode;
        WorkflowGraph.GraphNode approvalNode = findApprovalNodeByPath(g, path, pausedNode);
        if (approvalNode == null || !NODE_APPROVAL.equals(approvalNode.getType())) {
            throw new BizException("断点节点不在当前工作流中，工作流可能已被修改");
        }
        String commentText = comment == null ? "" : comment;
        String approverNm = approverName(approver);
        long now = System.currentTimeMillis();
        ApprovalDecision d = new ApprovalDecision();
        d.decision = DECISION_REJECT.equals(decision) ? DECISION_REJECT : DECISION_APPROVE;
        d.comment = commentText;
        d.approverName = approverNm;
        d.requestedAt = snap.pausedRequestedAt > 0 ? snap.pausedRequestedAt : now;
        d.decidedAt = now;
        if (snap.decisions == null) {
            snap.decisions = new LinkedHashMap<>();
        }
        snap.decisions.put(path, d);

        // 决策先落库（串联下一个审批时，当前任务必须已处理）
        approval.setStatus(DECISION_REJECT.equals(d.decision) ? "REJECTED" : "APPROVED");
        approval.setComment(commentText);
        approval.setApproverId(approver.getUserId());
        approval.setApproverName(approverNm);
        approvalMapper.decide(approval);

        ExecState st = new ExecState();
        st.modelCalls.set(Math.max(0, snap.modelCalls));
        if (snap.elapsed != null) {
            st.elapsedBase = new HashMap<>(snap.elapsed);
        }
        st.memo = new Memo();
        if (snap.memo != null) {
            st.memo.entries.putAll(snap.memo);
        }
        st.memo.decisions.putAll(snap.decisions);
        st.promptTokens = Math.max(0, snap.basePromptTokens);
        st.completionTokens = Math.max(0, snap.baseCompletionTokens);
        st.pathPrefix = "";

        Map<String, Object> inputs = snap.inputs == null ? new LinkedHashMap<>() : snap.inputs;
        try {
            ExecOutcome oc = executeNodes(wf, g, nodeMap, order, st, snap.question, 0, snap.submitterId);
            run.setStatus(oc.runError == null ? STATUS_SUCCESS : STATUS_ERROR);
            run.setOutputText(oc.outputText());
            run.setErrorMsg(limitText(oc.runError, 1000));
            run.setCurrentNode(null);
            run.setResumeJson(null);
            run.setNodeRunsJson(serializeRuns(st));
            run.setDurationMs(elapsed(snap.t0));
            run.setPromptTokens(st.promptTokens);
            run.setCompletionTokens(st.completionTokens);
            runMapper.updateResume(run);
            return toRunVO(runMapper.get(run.getId()));
        } catch (SuspendSignal ss) {
            // 串联下一个审批（顶层或容器内）：再次保存断点并生成新的审批任务
            run.setStatus(STATUS_WAITING);
            run.setCurrentNode(ss.node.getId());
            run.setResumeJson(snapshot(st, snap.question, inputs, snap.source, snap.submitterId, snap.t0, ss));
            run.setNodeRunsJson(serializeRuns(st));
            run.setOutputText(null);
            run.setErrorMsg(null);
            run.setDurationMs(elapsed(snap.t0));
            run.setPromptTokens(st.promptTokens);
            run.setCompletionTokens(st.completionTokens);
            runMapper.updateResume(run);
            createApprovalTask(run, ss.node);
            return toRunVO(runMapper.get(run.getId()));
        } catch (RejectSignal rs) {
            for (String nid : order) {
                if (!st.runs.containsKey(nid)) {
                    NodeRunVO sk = newNodeRun(nodeMap.get(nid), STATUS_SKIPPED);
                    sk.setDurationMs(0);
                    sk.setSummary("审批驳回，未执行");
                    st.runs.put(nid, sk);
                }
            }
            run.setStatus(STATUS_REJECTED);
            run.setOutputText("");
            run.setErrorMsg(limitText(rs.getMessage(), 1000));
            run.setCurrentNode(null);
            run.setResumeJson(null);
            run.setNodeRunsJson(serializeRuns(st));
            run.setDurationMs(elapsed(snap.t0));
            run.setPromptTokens(st.promptTokens);
            run.setCompletionTokens(st.completionTokens);
            runMapper.updateResume(run);
            return toRunVO(runMapper.get(run.getId()));
        }
    }

    /**
     * 按断点路径（如 appr_1 / lp_1#2/appr_1 / par_1#b1/appr_1 / lp_1#1/lp_2#1/appr_1）
     * 在工作流图（含嵌套子流程）中定位审批节点，用于续跑时校验工作流未被改坏。
     */
    private WorkflowGraph.GraphNode findApprovalNodeByPath(WorkflowGraph root, String path, String pausedNode) {
        if (root == null || !StringUtils.hasText(path) || !StringUtils.hasText(pausedNode)) {
            return null;
        }
        String[] segs = path.split("/");
        if (segs.length == 0 || !pausedNode.equals(segs[segs.length - 1])) {
            return null;
        }
        WorkflowGraph cur = root;
        for (int i = 0; i < segs.length - 1; i++) {
            String frame = segs[i];
            int hash = frame.indexOf('#');
            if (hash <= 0 || hash == frame.length() - 1) {
                return null;
            }
            String cid = frame.substring(0, hash);
            String key = frame.substring(hash + 1);
            WorkflowGraph.GraphNode c = null;
            if (cur.getNodes() != null) {
                for (WorkflowGraph.GraphNode n : cur.getNodes()) {
                    if (cid.equals(n.getId())) {
                        c = n;
                        break;
                    }
                }
            }
            if (c == null) {
                return null;
            }
            WorkflowGraph next = null;
            if (NODE_LOOP.equals(c.getType())) {
                if (key.chars().allMatch(Character::isDigit)) {
                    next = subGraphOrNull(cfg(c).get("subGraph"));
                }
            } else if (NODE_PARALLEL.equals(c.getType())) {
                Object raw = cfg(c).get("branches");
                if (raw instanceof Collection<?> bc) {
                    for (Object item : bc) {
                        if (!(item instanceof Map<?, ?>)) {
                            continue;
                        }
                        Map<String, Object> b = mapOf(item);
                        if (key.equals(str(b.get("key")).trim())) {
                            next = subGraphOrNull(b.get("subGraph"));
                            break;
                        }
                    }
                }
            }
            if (next == null) {
                return null;
            }
            cur = next;
        }
        if (cur.getNodes() != null) {
            for (WorkflowGraph.GraphNode n : cur.getNodes()) {
                if (pausedNode.equals(n.getId())) {
                    return n;
                }
            }
        }
        return null;
    }

    /** 兼容旧版断点（仅顶层审批）：已成功的顶层节点转成记忆条目，后续按重放逻辑续跑 */
    private void convertLegacySnapshot(ResumeSnapshot snap, Map<String, WorkflowGraph.GraphNode> nodeMap,
                                       String pausedNode) {
        snap.memo = new LinkedHashMap<>();
        snap.decisions = new LinkedHashMap<>();
        snap.pausedPath = pausedNode;
        snap.basePromptTokens = Math.max(0, snap.promptTokens);
        snap.baseCompletionTokens = Math.max(0, snap.completionTokens);
        snap.promptTokens = 0;
        snap.completionTokens = 0;
        snap.elapsed = new LinkedHashMap<>();
        if (snap.runs != null) {
            for (NodeRunVO v : snap.runs) {
                if (v == null || !StringUtils.hasText(v.getNodeId())) {
                    continue;
                }
                if (!STATUS_SUCCESS.equals(v.getStatus())) {
                    continue;
                }
                WorkflowGraph.GraphNode n = nodeMap.get(v.getNodeId());
                if (n == null) {
                    continue;
                }
                MemoEntry e = new MemoEntry();
                e.path = v.getNodeId();
                e.nodeId = v.getNodeId();
                e.type = n.getType();
                e.label = displayName(n);
                e.run = v;
                e.out = snap.ctx == null ? null : snap.ctx.get(v.getNodeId());
                e.outputText = v.getOutputText();
                snap.memo.put(e.path, e);
            }
        }
        snap.runs = null;
        snap.ctx = null;
        snap.outputs = null;
    }

    private String approverName(LoginUser u) {
        if (u == null) {
            return "未知";
        }
        return StringUtils.hasText(u.getRealName()) ? u.getRealName() : u.getUsername();
    }

    private String serializeRuns(ExecState st) {
        try {
            return om.writeValueAsString(new ArrayList<>(st.runs.values()));
        } catch (Exception e) {
            log.warn("serialize node runs failed: {}", e.toString());
            return "[]";
        }
    }

    private int elapsed(long t0) {
        return t0 <= 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - t0);
    }

    private ResumeSnapshot readSnapshot(String json) {
        if (!StringUtils.hasText(json)) {
            throw new BizException("审批断点丢失，无法续跑");
        }
        try {
            return om.readValue(json, ResumeSnapshot.class);
        } catch (Exception e) {
            throw new BizException("审批断点解析失败：" + e.getMessage());
        }
    }

    /** 执行结果：完成（成功或失败）；暂停 / 驳回以中断信号向上抛出 */
    private static class ExecOutcome {
        String runError;
        String output;

        static ExecOutcome done(String output, String runError) {
            ExecOutcome o = new ExecOutcome();
            o.output = output;
            o.runError = runError;
            return o;
        }

        String outputText() {
            return output == null ? "" : output;
        }
    }

    /** 审批中断信号基类（暂停 / 驳回），贯穿顶层与容器子流程，携带节点明细链与各帧耗时 */
    private static abstract class InterruptSignal extends RuntimeException {
        final String path;
        final WorkflowGraph.GraphNode node;
        final long requestedAt = System.currentTimeMillis();
        final Map<String, Long> elapsed = new HashMap<>();
        NodeRunVO pendingRun;

        InterruptSignal(String path, WorkflowGraph.GraphNode node, String message) {
            super(message, null, false, false);
            this.path = path;
            this.node = node;
        }
    }

    /** 审批暂停：等待人工决策 */
    private static class SuspendSignal extends InterruptSignal {
        SuspendSignal(String path, WorkflowGraph.GraphNode node, NodeRunVO waitingRun) {
            super(path, node, null);
            this.pendingRun = waitingRun;
        }
    }

    /** 审批驳回：运行终止 */
    private static class RejectSignal extends InterruptSignal {
        RejectSignal(String path, WorkflowGraph.GraphNode node, String message) {
            super(path, node, message);
        }
    }

    /** 断点快照（JSON 序列化到 workflow_run.resume_json） */
    @lombok.Data
    public static class ResumeSnapshot {
        String question;
        Map<String, Object> inputs = new LinkedHashMap<>();
        String source;
        Long submitterId;
        long t0;
        int modelCalls;
        /** 已执行叶子节点的记忆结果（path -> 结果），重放时复用 */
        Map<String, MemoEntry> memo;
        /** 已决策的审批（path -> 决定） */
        Map<String, ApprovalDecision> decisions;
        /** 暂停所在审批路径（顶层为节点 id；容器内为 容器#轮次/分支/节点） */
        String pausedPath;
        String pausedNode;
        long pausedRequestedAt;
        /** 各容器帧已耗时（ms），续跑后累加 */
        Map<String, Long> elapsed = new LinkedHashMap<>();
        // ---- 旧版快照字段（仅读取兼容，转换为 memo 重放） ----
        int promptTokens;
        int completionTokens;
        Map<String, Map<String, Object>> ctx = new LinkedHashMap<>();
        List<NodeRunVO> runs = new ArrayList<>();
        List<String> outputs = new ArrayList<>();
        int basePromptTokens;
        int baseCompletionTokens;
    }

    /** 断点重放记忆条目：一个已成功执行的叶子节点结果 */
    @lombok.Data
    public static class MemoEntry {
        String path;
        String nodeId;
        String type;
        String label;
        NodeRunVO run;
        Map<String, Object> out = new LinkedHashMap<>();
        String outputText;
        int promptTokens;
        int completionTokens;
    }

    /** 审批决定 */
    @lombok.Data
    public static class ApprovalDecision {
        String decision;
        String comment;
        String approverName;
        long requestedAt;
        long decidedAt;
    }

    private boolean isActive(WorkflowGraph.GraphNode n, WorkflowGraph g,
                             Map<String, WorkflowGraph.GraphNode> nodeMap, ExecState st) {
        boolean hasIncoming = false;
        for (WorkflowGraph.GraphEdge e : g.getEdges()) {
            if (!n.getId().equals(e.getTarget())) {
                continue;
            }
            hasIncoming = true;
            NodeRunVO sr = st.runs.get(e.getSource());
            if (sr == null || !STATUS_SUCCESS.equals(sr.getStatus())) {
                continue;
            }
            WorkflowGraph.GraphNode src = nodeMap.get(e.getSource());
            if (src != null && NODE_CONDITION.equals(src.getType())) {
                Map<String, Object> out = st.ctx.get(e.getSource());
                String branch = out == null ? null : String.valueOf(out.get("branch"));
                if (branch != null && branch.equals(normalizeHandle(e.getSourceHandle()))) {
                    return true;
                }
            } else {
                return true;
            }
        }
        // 无入边的入口节点（顶层为 start / 子流程的入口节点）视为激活
        return !hasIncoming;
    }

    private NodeResult execNode(WorkflowGraph.GraphNode n, WorkflowGraph g, List<String> order,
                                ExecState st, String question, WorkflowDef wf) {
        return switch (n.getType()) {
            case NODE_KB -> execKb(n, st);
            case NODE_ONT -> execOnt(n, st);
            case NODE_TOOL -> execTool(n, st);
            case NODE_LLM -> execLlm(n, g, order, st, question);
            case NODE_CONDITION -> execCondition(n, st);
            case NODE_OUTPUT -> execOutput(n, g, order, st);
            case NODE_LOOP -> execLoop(n, st, question, wf);
            case NODE_PARALLEL -> execParallel(n, st, question, wf);
            case NODE_SUBFLOW -> execSubflow(n, st, question, wf);
            default -> throw new BizException("不支持的节点类型：" + n.getType());
        };
    }

    private NodeResult execKb(WorkflowGraph.GraphNode n, ExecState st) {
        Map<String, Object> cfg = cfg(n);
        Render rq = render(str(cfg.get("query"), "{{start.question}}"), st.ctx);
        String query = rq.text().trim();
        if (query.isEmpty()) {
            throw new BizException("检索问题为空");
        }
        List<Long> kbIds = parseLongList(cfg.get("kbIds"));
        if (kbIds.isEmpty()) {
            throw new BizException("未选择知识库");
        }
        int topK = clampInt(cfg.get("topK"), 4, 1, 8);
        List<SearchHitVO> hits = new ArrayList<>();
        List<String> warn = new ArrayList<>();
        for (Long kbId : kbIds) {
            try (TraceContext.Span sp = TraceContext.span("KB_SEARCH", "知识库检索")) {
                SearchReq sr = new SearchReq();
                sr.setKbId(kbId);
                sr.setQuery(query);
                sr.setTopK(topK);
                List<SearchHitVO> part = kbService.search(sr);
                if (part != null) {
                    hits.addAll(part);
                }
                sp.detail(Map.of("kbId", kbId, "hits", part == null ? 0 : part.size()));
            } catch (BizException e) {
                warn.add("知识库#" + kbId + " 跳过：" + e.getMessage());
            }
        }
        hits.sort((a, b) -> Double.compare(
                b.getScore() == null ? 0 : b.getScore(),
                a.getScore() == null ? 0 : a.getScore()));
        if (hits.size() > topK) {
            hits = new ArrayList<>(hits.subList(0, topK));
        }
        String text = formatKbText(hits);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("query", query);
        out.put("hits", hits);
        out.put("count", hits.size());
        out.put("text", text);
        String summary = "命中 " + hits.size() + " 条片段";
        if (!warn.isEmpty()) {
            summary += "；" + String.join("；", warn);
        }
        List<String> missing = new ArrayList<>(rq.missing());
        return new NodeResult(out, summary, text.isEmpty() ? "（无命中）" : text, missing);
    }

    private NodeResult execOnt(WorkflowGraph.GraphNode n, ExecState st) {
        Map<String, Object> cfg = cfg(n);
        Render rq = render(str(cfg.get("query"), "{{start.question}}"), st.ctx);
        String query = rq.text().trim();
        if (query.isEmpty()) {
            throw new BizException("检索问题为空");
        }
        List<Long> domainIds = parseLongList(cfg.get("domainIds"));
        if (domainIds.isEmpty()) {
            throw new BizException("未选择本体域");
        }
        if (domainIds.size() > MAX_DOMAINS) {
            domainIds = new ArrayList<>(domainIds.subList(0, MAX_DOMAINS));
        }
        int limit = clampInt(cfg.get("limit"), 8, 1, 20);
        OntFacts facts;
        try (TraceContext.Span sp = TraceContext.span("ONT_RETRIEVE", "本体召回")) {
            facts = contextService.retrieve(domainIds, query, null, limit);
            sp.detail(Map.of("domainIds", domainIds, "instances",
                    facts.getInstances() == null ? 0 : facts.getInstances().size(), "edges",
                    facts.getEdges() == null ? 0 : facts.getEdges().size()));
        }
        List<OntInstanceFact> ins = facts.getInstances() == null ? List.of() : facts.getInstances();
        List<OntEdgeFact> eds = facts.getEdges() == null ? List.of() : facts.getEdges();
        String text = formatOntText(facts);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("query", query);
        out.put("count", ins.size());
        out.put("edgeCount", eds.size());
        out.put("instances", ins);
        out.put("edges", eds);
        out.put("text", text);
        String summary = "召回 " + ins.size() + " 个实体、" + eds.size() + " 条关系";
        return new NodeResult(out, summary, text.isEmpty() ? "（无命中）" : text, new ArrayList<>(rq.missing()));
    }

    private NodeResult execTool(WorkflowGraph.GraphNode n, ExecState st) {
        Map<String, Object> cfg = cfg(n);
        Long toolId = parseLong(cfg.get("toolId"));
        if (toolId == null) {
            throw new BizException("未选择工具");
        }
        ToolDef def = toolService.requireBindableTool(toolId);
        List<String> missing = new ArrayList<>();
        Map<String, Object> argsCfg = mapOf(cfg.get("args"));
        List<ToolParam> params = toolService.parseParams(def.getParamsJson());
        Map<String, Object> args = new LinkedHashMap<>();
        if (params != null) {
            for (ToolParam p : params) {
                if (p == null || !StringUtils.hasText(p.getName())) {
                    continue;
                }
                String tpl = str(argsCfg.get(p.getName()));
                Render r = render(tpl, st.ctx);
                missing.addAll(r.missing());
                args.put(p.getName(), coerce(r.text(), p.getType(), p.getName()));
            }
        }
        ToolCallFact fact;
        try (TraceContext.Span sp = TraceContext.span("TOOL", "工具调用 · " + def.getCode())) {
            fact = toolService.executeForWorkflow(def, args);
            sp.detail(Map.of("toolCode", def.getCode(), "status", fact.getStatus(),
                    "durationMs", fact.getDurationMs(), "args", args));
            if (!ToolService.STATUS_OK.equals(fact.getStatus())) {
                sp.error(fact.getErrorMsg());
            }
        }
        if (!ToolService.STATUS_OK.equals(fact.getStatus())) {
            throw new BizException("工具「" + def.getName() + "」调用失败：" + fact.getErrorMsg());
        }
        String result = fact.getResult() == null ? "" : fact.getResult();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("result", result);
        out.put("text", result);
        out.put("status", fact.getStatus());
        out.put("toolName", def.getName());
        return new NodeResult(out, "工具调用成功（" + def.getName() + "）", result, missing);
    }

    private NodeResult execLlm(WorkflowGraph.GraphNode n, WorkflowGraph g, List<String> order,
                               ExecState st, String question) {
        if (st.modelCalls.incrementAndGet() > MAX_MODEL_CALLS_PER_RUN) {
            throw new BizException("单次运行的模型调用次数超过上限（" + MAX_MODEL_CALLS_PER_RUN + " 次），请检查循环/并行配置");
        }
        Map<String, Object> cfg = cfg(n);
        Long modelId = parseLong(cfg.get("modelId"));
        AiModel model = modelId != null ? aiModelService.requireUsable(modelId) : aiModelService.requireDefault();

        List<String> missing = new ArrayList<>();
        Render rs = render(str(cfg.get("systemPrompt")), st.ctx);
        missing.addAll(rs.missing());
        String system = rs.text().trim();
        if (system.isEmpty()) {
            system = DEFAULT_LLM_SYSTEM;
        }

        boolean autoCtx = !"none".equalsIgnoreCase(str(cfg.get("contextMode"), "auto"))
                && !Boolean.FALSE.equals(cfg.get("contextMode"));
        StringBuilder ub = new StringBuilder();
        if (autoCtx) {
            Set<String> anc = ancestors(n.getId(), g);
            for (String nid : order) {
                if (!anc.contains(nid)) {
                    continue;
                }
                WorkflowGraph.GraphNode up = nodeById(g, nid);
                if (up == null) {
                    continue;
                }
                String t = up.getType();
                if (!NODE_KB.equals(t) && !NODE_ONT.equals(t) && !NODE_TOOL.equals(t)) {
                    continue;
                }
                NodeRunVO ur = st.runs.get(nid);
                if (ur == null || !STATUS_SUCCESS.equals(ur.getStatus())) {
                    continue;
                }
                Map<String, Object> uo = st.ctx.get(nid);
                String text = uo == null ? "" : str(uo.get("text"));
                if (!text.isBlank()) {
                    ub.append(text).append("\n\n");
                }
            }
        }
        Render ru = render(str(cfg.get("userPrompt")), st.ctx);
        missing.addAll(ru.missing());
        String up = ru.text().trim();
        if (!up.isEmpty()) {
            ub.append(up);
        } else {
            ub.append("【问题】\n").append(question);
        }
        String userContent = ub.toString().trim();

        List<Map<String, String>> messages = AiClient.messages(system, userContent);
        AiClient.ChatResult res;
        try (TraceContext.Span sp = TraceContext.span("LLM", "工作流模型调用")) {
            res = aiClient.chat(model, messages, null, null);
            sp.detail(Map.of("model", res.model(), "promptTokens", res.promptTokens(),
                    "completionTokens", res.completionTokens()));
        }
        st.promptTokens += res.promptTokens();
        st.completionTokens += res.completionTokens();
        TraceContext.Ctx tctx = TraceContext.current();
        if (tctx != null) {
            tctx.addTokens(res.promptTokens(), res.completionTokens());
        }
        String content = res.content() == null ? "" : res.content();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", content);
        out.put("answer", content);
        out.put("count", content.length());
        out.put("model", StringUtils.hasText(res.model()) ? res.model() : model.getModel());
        String summary = "模型输出 " + content.length() + " 字（" + (StringUtils.hasText(res.model()) ? res.model() : model.getModel()) + "）";
        return new NodeResult(out, summary, content, missing);
    }

    // ==================== 容器节点：循环 / 并行 ====================

    private NodeResult execLoop(WorkflowGraph.GraphNode n, ExecState st, String question, WorkflowDef wf) {
        Map<String, Object> cfg = cfg(n);
        String mode = str(cfg.get("mode"), "COUNT").trim().toUpperCase(Locale.ROOT);
        int maxIterations = clampInt(cfg.get("maxIterations"), 10, 1, MAX_LOOP_ITERATIONS);
        boolean collectLast = "last".equalsIgnoreCase(str(cfg.get("collect"), "append").trim());
        WorkflowGraph sub = requireSubGraph(n, cfg, "循环节点「" + displayName(n) + "」");
        Map<String, Object> brCfg = mapOf(cfg.get("breakRules"));
        List<Map<String, Object>> breakRules = conditionRules(brCfg);
        String breakLogic = parseLogic(brCfg.get("logic"));
        List<Object> items = new ArrayList<>();
        int rounds;
        switch (mode) {
            case "COUNT" -> rounds = clampInt(cfg.get("count"), 1, 1, MAX_LOOP_ITERATIONS);
            case "FOR_EACH" -> {
                items = resolveItems(n, cfg.get("items"), st.ctx);
                if (items.isEmpty()) {
                    throw new BizException("循环节点「" + displayName(n) + "」没有可迭代的项");
                }
                if (items.size() > maxIterations) {
                    throw new BizException("循环节点「" + displayName(n) + "」迭代项共 " + items.size()
                            + " 项，超过最大迭代次数 " + maxIterations + "，请调大 maxIterations 或减少数据");
                }
                rounds = items.size();
            }
            case "CONDITION" -> {
                if (breakRules.isEmpty()) {
                    throw new BizException("循环节点「" + displayName(n) + "」未配置退出条件");
                }
                rounds = maxIterations;
            }
            default -> throw new BizException("循环节点「" + displayName(n) + "」的模式不支持：" + mode);
        }
        List<NodeRunVO> children = new ArrayList<>();
        List<String> roundTexts = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        int promptSum = 0;
        int completionSum = 0;
        int executed = 0;
        boolean broke = false;
        for (int i = 1; i <= rounds; i++) {
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("iteration", i);
            vars.put("index", i - 1);
            vars.put("total", rounds);
            if ("FOR_EACH".equals(mode)) {
                Object it = items.get(i - 1);
                vars.put("item", it == null ? "" : it);
                vars.put("itemText", stringify(it));
            }
            Map<String, Map<String, Object>> extra = new LinkedHashMap<>();
            extra.put(n.getId(), vars);
            String roundKey = st.pathPrefix + n.getId() + "#" + i;
            String roundPrefix = roundKey + "/";
            long roundStart = System.currentTimeMillis();
            SubExec se;
            try {
                se = runSubGraph(wf, n, sub, st, question, extra, roundPrefix);
            } catch (InterruptSignal sig) {
                // 轮次内审批暂停 / 驳回：记录本轮耗时并包装轮次明细后向上传递
                sig.elapsed.merge(roundKey, Math.max(0, System.currentTimeMillis() - roundStart), Long::sum);
                NodeRunVO round = new NodeRunVO();
                round.setNodeId(n.getId() + "#" + i);
                round.setType("iteration");
                round.setLabel("第 " + i + " 轮");
                round.setAttempts(1);
                long used = sig.elapsed.getOrDefault(roundKey, 0L);
                round.setDurationMs((int) Math.min(Integer.MAX_VALUE, baseMs(st, roundKey) + used));
                round.setChildren(sig.pendingRun == null ? null : List.of(sig.pendingRun));
                if (sig instanceof RejectSignal rs) {
                    round.setStatus(STATUS_ERROR);
                    round.setError(limitText(rs.getMessage(), 1000));
                    round.setSummary("执行失败：" + abbreviate(rs.getMessage(), 80));
                } else {
                    round.setStatus(STATUS_WAITING);
                    round.setSummary("等待审批");
                }
                sig.pendingRun = round;
                throw sig;
            }
            promptSum += se.promptTokens;
            completionSum += se.completionTokens;
            executed = i;

            NodeRunVO round = new NodeRunVO();
            round.setNodeId(n.getId() + "#" + i);
            round.setType("iteration");
            round.setLabel("第 " + i + " 轮");
            round.setAttempts(1);
            round.setDurationMs((int) Math.min(Integer.MAX_VALUE, baseMs(st, roundKey) + se.durationMs));
            round.setChildren(se.runs);
            children.add(round);
            if (se.error) {
                round.setStatus(STATUS_ERROR);
                round.setError(limitText(se.errorMsg, 1000));
                round.setSummary("执行失败：" + abbreviate(se.errorMsg, 80));
                st.promptTokens += promptSum;
                st.completionTokens += completionSum;
                throw new ContainerFailure("循环第 " + i + " 轮执行失败：" + se.errorMsg, children, executed);
            }
            String text = se.text == null ? "" : se.text.trim();
            round.setStatus(STATUS_SUCCESS);
            round.setSummary(text.isEmpty() ? "本轮无输出" : "本轮输出 " + text.length() + " 字");
            round.setOutputText(limitText(text, MAX_NODE_OUTPUT_CHARS));
            roundTexts.add(text);

            if (!breakRules.isEmpty()) {
                Map<String, Map<String, Object>> evalCtx = new HashMap<>(st.ctx);
                evalCtx.putAll(se.ctx);
                evalCtx.put(n.getId(), vars);
                List<String> bm = new ArrayList<>();
                boolean hit = evalRuleSet(breakLogic, breakRules, evalCtx, bm);
                missing.addAll(bm);
                if (hit) {
                    broke = true;
                    break;
                }
            }
        }
        st.promptTokens += promptSum;
        st.completionTokens += completionSum;
        if ("CONDITION".equals(mode) && !broke) {
            throw new ContainerFailure("循环条件未在最大迭代次数（" + maxIterations + "）内满足", children, executed);
        }
        List<String> nonEmpty = new ArrayList<>();
        for (String t : roundTexts) {
            if (!t.isEmpty()) {
                nonEmpty.add(t);
            }
        }
        String text = collectLast ? (roundTexts.isEmpty() ? "" : roundTexts.get(roundTexts.size() - 1))
                : String.join("\n\n", nonEmpty);
        if (text.trim().isEmpty()) {
            throw new ContainerFailure("循环共执行 " + executed + " 轮但没有任何输出内容（请检查子流程的输出节点）", children, executed);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", text);
        out.put("count", executed);
        out.put("iterations", executed);
        String summary = "循环执行 " + executed + " 轮（" + mode + "，" + (collectLast ? "取末轮" : "汇总各轮")
                + (broke ? "，条件命中提前退出" : "") + "）";
        return new NodeResult(out, summary, text, missing, children, executed);
    }

    private NodeResult execParallel(WorkflowGraph.GraphNode n, ExecState st, String question, WorkflowDef wf) {
        Map<String, Object> cfg = cfg(n);
        List<BranchMeta> metas = new ArrayList<>();
        Object rawBranches = cfg.get("branches");
        if (rawBranches instanceof Collection<?> bc) {
            for (Object item : bc) {
                if (!(item instanceof Map<?, ?>)) {
                    continue;
                }
                Map<String, Object> b = mapOf(item);
                BranchMeta bm = new BranchMeta();
                bm.key = str(b.get("key")).trim();
                bm.label = str(b.get("label")).trim();
                bm.sub = requireSubGraph(n, b, "并行节点「" + displayName(n) + "」分支「" + bm.key + "」");
                metas.add(bm);
            }
        }
        if (metas.isEmpty()) {
            throw new BizException("并行节点「" + displayName(n) + "」未配置分支");
        }
        if (parallelExecutor == null) {
            throw new BizException("并行执行器未初始化，无法执行并行节点");
        }
        String join = str(cfg.get("join"), "ALL").trim().toUpperCase(Locale.ROOT);
        String failMode = str(cfg.get("failMode"), "FAIL_FAST").trim().toUpperCase(Locale.ROOT);
        int timeoutMs = clampInt(cfg.get("timeoutMs"), 60000, 1000, 300000);
        int nOfM = clampInt(cfg.get("nOfM"), 1, 1, metas.size());
        long deadline = System.currentTimeMillis() + timeoutMs;

        LoginUser login = UserContext.get();
        TraceContext.Ctx parentTrace = TraceContext.current();
        List<TraceContext.Ctx> forkCtxs = new ArrayList<>();
        for (int i = 0; i < metas.size(); i++) {
            forkCtxs.add(parentTrace == null ? null : TraceContext.fork(parentTrace));
        }
        ExecutorCompletionService<BranchExec> ecs = new ExecutorCompletionService<>(parallelExecutor);
        List<Future<BranchExec>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < metas.size(); i++) {
                final BranchMeta bm = metas.get(i);
                final TraceContext.Ctx forkCtx = forkCtxs.get(i);
                final String branchFrame = st.pathPrefix + n.getId() + "#" + bm.key;
                futures.add(ecs.submit(() -> {
                    if (forkCtx != null) {
                        TraceContext.attach(forkCtx);
                    }
                    if (login != null) {
                        UserContext.set(login);
                    }
                    long bStart = System.currentTimeMillis();
                    try {
                        SubExec se = runSubGraph(wf, n, bm.sub, st, question, null, branchFrame + "/");
                        return new BranchExec(bm.key, se, forkCtx, null, null);
                    } catch (SuspendSignal ss) {
                        ss.elapsed.merge(branchFrame, Math.max(0, System.currentTimeMillis() - bStart), Long::sum);
                        return new BranchExec(bm.key, null, forkCtx, ss, null);
                    } catch (RejectSignal rs) {
                        rs.elapsed.merge(branchFrame, Math.max(0, System.currentTimeMillis() - bStart), Long::sum);
                        return new BranchExec(bm.key, null, forkCtx, null, rs);
                    } catch (Throwable t) {
                        return new BranchExec(bm.key, new SubExec(throwableMsg(t)), forkCtx, null, null);
                    } finally {
                        UserContext.clear();
                        if (forkCtx != null) {
                            TraceContext.detach(forkCtx);
                        }
                    }
                }));
            }
        } catch (RejectedExecutionException re) {
            for (Future<BranchExec> f : futures) {
                f.cancel(true);
            }
            throw new BizException("并行执行线程池繁忙，请稍后重试");
        }

        int total = metas.size();
        Map<String, BranchExec> done = new HashMap<>();
        boolean timedOut = false;
        String fatalError = null;
        BranchExec hit = null;
        try {
            while (done.size() < total) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) {
                    timedOut = true;
                    break;
                }
                Future<BranchExec> f = ecs.poll(remain, TimeUnit.MILLISECONDS);
                if (f == null) {
                    timedOut = true;
                    break;
                }
                BranchExec be = f.get();
                done.put(be.key, be);
                if (be.paused != null || be.rejected != null) {
                    // 分支内审批暂停 / 驳回：不再等待其它分支，取消未完成任务后向外传递
                    hit = be;
                    break;
                }
                if (be.se != null && be.se.error && "FAIL_FAST".equals(failMode)) {
                    break;
                }
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            for (Future<BranchExec> f : futures) {
                f.cancel(true);
            }
            throw new BizException("并行执行被中断");
        } catch (ExecutionException ee) {
            fatalError = "并行分支执行异常：" + throwableMsg(ee.getCause() == null ? ee : ee.getCause());
        }
        for (Future<BranchExec> f : futures) {
            if (!f.isDone()) {
                f.cancel(true);
            }
        }

        if (hit != null) {
            // 分支内审批暂停 / 驳回：包装分支明细后向上传递（其它分支已完成的结果已记忆，续跑时复用）
            InterruptSignal sig = hit.rejected != null ? hit.rejected : hit.paused;
            String frameKey = st.pathPrefix + n.getId() + "#" + hit.key;
            String label = hit.key;
            for (BranchMeta bm : metas) {
                if (bm.key.equals(hit.key)) {
                    label = StringUtils.hasText(bm.label) ? bm.label : hit.key;
                    break;
                }
            }
            NodeRunVO br = new NodeRunVO();
            br.setNodeId(n.getId() + "#" + hit.key);
            br.setType("branch");
            br.setLabel(label);
            br.setAttempts(1);
            long used = sig.elapsed.getOrDefault(frameKey, 0L);
            br.setDurationMs((int) Math.min(Integer.MAX_VALUE, baseMs(st, frameKey) + used));
            br.setChildren(sig.pendingRun == null ? null : List.of(sig.pendingRun));
            if (sig instanceof RejectSignal rs) {
                br.setStatus(STATUS_ERROR);
                br.setError(limitText(rs.getMessage(), 1000));
                br.setSummary("执行失败：" + abbreviate(rs.getMessage(), 80));
            } else {
                br.setStatus(STATUS_WAITING);
                br.setSummary("等待审批");
            }
            sig.pendingRun = br;
            throw sig;
        }

        List<NodeRunVO> children = new ArrayList<>();
        Map<String, Map<String, Object>> branchOut = new LinkedHashMap<>();
        int success = 0;
        int failed = 0;
        int promptSum = 0;
        int completionSum = 0;
        List<String> errors = new ArrayList<>();
        for (BranchMeta bm : metas) {
            BranchExec be = done.get(bm.key);
            NodeRunVO br = new NodeRunVO();
            br.setNodeId(n.getId() + "#" + bm.key);
            br.setType("branch");
            br.setLabel(StringUtils.hasText(bm.label) ? bm.label : bm.key);
            br.setAttempts(1);
            String branchFrame = st.pathPrefix + n.getId() + "#" + bm.key;
            Map<String, Object> bo = new LinkedHashMap<>();
            if (be == null) {
                br.setStatus(STATUS_SKIPPED);
                br.setDurationMs(0);
                br.setSummary(timedOut ? "并行执行超时，分支未完成"
                        : ("FAIL_FAST".equals(failMode) ? "其他分支失败，未继续等待" : "未完成"));
                bo.put("text", "");
                bo.put("status", STATUS_SKIPPED);
                children.add(br);
                branchOut.put(bm.key, bo);
                continue;
            }
            if (be.se.error) {
                failed++;
                br.setStatus(STATUS_ERROR);
                br.setError(limitText(be.se.errorMsg, 1000));
                br.setSummary("执行失败：" + abbreviate(be.se.errorMsg, 80));
                bo.put("status", STATUS_ERROR);
                bo.put("error", be.se.errorMsg == null ? "" : be.se.errorMsg);
                errors.add("分支「" + br.getLabel() + "」：" + be.se.errorMsg);
            } else {
                success++;
                String text = be.se.text == null ? "" : be.se.text.trim();
                br.setStatus(STATUS_SUCCESS);
                br.setSummary(text.isEmpty() ? "分支无输出" : "分支输出 " + text.length() + " 字");
                br.setOutputText(limitText(text, MAX_NODE_OUTPUT_CHARS));
                bo.put("text", text);
                bo.put("status", STATUS_SUCCESS);
            }
            br.setDurationMs((int) Math.min(Integer.MAX_VALUE, baseMs(st, branchFrame) + be.se.durationMs));
            br.setChildren(be.se.runs);
            promptSum += be.se.promptTokens;
            completionSum += be.se.completionTokens;
            if (be.trace != null && parentTrace != null) {
                TraceContext.merge(parentTrace, be.trace);
            }
            children.add(br);
            branchOut.put(bm.key, bo);
        }
        st.promptTokens += promptSum;
        st.completionTokens += completionSum;

        if (fatalError != null) {
            throw new ContainerFailure(fatalError, children, null);
        }
        if (timedOut) {
            throw new ContainerFailure("并行执行超时（超过 " + timeoutMs + " 毫秒），已完成 "
                    + done.size() + "/" + total + " 个分支", children, null);
        }
        int required = switch (join) {
            case "ANY" -> 1;
            case "N_OF_M" -> nOfM;
            default -> total;
        };
        if (success < required) {
            String why = errors.isEmpty() ? "" : "：" + String.join("；", errors.size() > 3 ? errors.subList(0, 3) : errors)
                    + (errors.size() > 3 ? " 等" : "");
            throw new ContainerFailure("并行分支未达到汇聚要求（" + success + "/" + total + " 成功，需 " + required + "）" + why,
                    children, null);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("branches", branchOut);
        out.put("count", success);
        out.put("total", total);
        Map<String, Map<String, Object>> renderCtx = new HashMap<>(st.ctx);
        renderCtx.put(n.getId(), out);
        String tpl = str(cfg.get("mergeTemplate"));
        List<String> missing = new ArrayList<>();
        String merged;
        if (StringUtils.hasText(tpl)) {
            Render r = render(tpl, renderCtx);
            missing.addAll(r.missing());
            merged = r.text().trim();
        } else {
            List<String> texts = new ArrayList<>();
            for (Map<String, Object> bo : branchOut.values()) {
                String t = str(bo.get("text")).trim();
                if (!t.isEmpty()) {
                    texts.add(t);
                }
            }
            merged = String.join("\n\n", texts);
        }
        if (merged.isEmpty()) {
            throw new ContainerFailure("并行各分支均无输出内容（请检查分支子流程的输出节点）", children, null);
        }
        out.put("text", merged);
        String summary = "并行 " + total + " 个分支（" + join + "）：成功 " + success + "，失败 " + failed
                + (failed > 0 && !errors.isEmpty() ? "（" + String.join("；", errors.size() > 2 ? errors.subList(0, 2) : errors)
                + (errors.size() > 2 ? " 等" : "") + "）" : "");
        return new NodeResult(out, summary, merged, missing, children, null);
    }

    // ==================== 子工作流节点 ====================

    /**
     * 调用另一个已发布工作流：防递归（目标不能在当前调用链中）、嵌套层数上限 MAX_SUBFLOW_DEPTH，
     * 输入映射渲染为子流程入参，超时可配；子流程作为独立运行记录落库，节点明细作为 children 回显。
     */
    private NodeResult execSubflow(WorkflowGraph.GraphNode n, ExecState st, String question, WorkflowDef wf) {
        Map<String, Object> cfg = cfg(n);
        String who = "子工作流节点「" + displayName(n) + "」";
        Long targetId = parseLong(cfg.get("workflowId"));
        if (targetId == null) {
            throw new BizException(who + "未选择目标工作流");
        }
        Deque<Long> stack = SUBFLOW_STACK.get();
        if (targetId.equals(wf.getId()) || stack.contains(targetId)) {
            throw new BizException(who + "递归调用工作流 #" + targetId + "（目标工作流已在当前调用链中）");
        }
        if (stack.size() >= MAX_SUBFLOW_DEPTH) {
            throw new BizException(who + "嵌套超过 " + MAX_SUBFLOW_DEPTH + " 层，已拒绝调用");
        }
        WorkflowDef target = defMapper.get(targetId);
        if (target == null) {
            throw new BizException(who + "目标工作流不存在（#" + targetId + "）");
        }
        if (!Integer.valueOf(1).equals(target.getStatus())) {
            throw new BizException(who + "目标工作流「" + target.getName() + "」未发布或已停用");
        }

        List<String> missing = new ArrayList<>();
        Map<String, Object> inputs = new LinkedHashMap<>();
        Map<String, Object> mapping = mapOf(cfg.get("inputMapping"));
        for (Map.Entry<String, Object> en : mapping.entrySet()) {
            Render r = render(str(en.getValue()), st.ctx);
            missing.addAll(r.missing());
            inputs.put(en.getKey(), r.text());
        }
        String childQuestion = question;
        Object qTpl = cfg.get("question");
        if (StringUtils.hasText(str(qTpl))) {
            Render rq = render(str(qTpl), st.ctx);
            missing.addAll(rq.missing());
            childQuestion = rq.text().trim();
        } else {
            Object q = inputs.remove("question");
            if (q != null) {
                childQuestion = String.valueOf(q);
            }
        }
        WorkflowRunReq childReq = new WorkflowRunReq();
        childReq.setQuestion(childQuestion);
        childReq.setInputs(inputs);
        final int timeout = clampInt(cfg.get("timeoutMs"), DEFAULT_SUBFLOW_TIMEOUT_MS,
                1000, MAX_SUBFLOW_TIMEOUT_MS);

        LoginUser login = UserContext.get();
        TraceContext.Ctx parentTrace = TraceContext.current();
        final TraceContext.Ctx forkCtx = parentTrace == null ? null : TraceContext.fork(parentTrace);
        stack.push(targetId);
        WorkflowRunVO child;
        try {
            Future<WorkflowRunVO> future = parallelExecutor.submit(() -> {
                if (forkCtx != null) {
                    TraceContext.attach(forkCtx);
                }
                if (login != null) {
                    UserContext.set(login);
                }
                try {
                    return doRun(target, childReq, SOURCE_SUBFLOW);
                } finally {
                    UserContext.clear();
                    if (forkCtx != null) {
                        TraceContext.detach(forkCtx);
                    }
                }
            });
            try {
                child = future.get(timeout, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                future.cancel(true);
                throw new BizException(who + "执行超时（" + timeout + "ms）");
            } catch (InterruptedException ie) {
                future.cancel(true);
                Thread.currentThread().interrupt();
                throw new BizException(who + "执行被中断");
            } catch (ExecutionException ee) {
                Throwable cause = ee.getCause() == null ? ee : ee.getCause();
                throw new BizException(who + "执行失败：" + throwableMsg(cause));
            }
        } finally {
            stack.pop();
            if (forkCtx != null && parentTrace != null) {
                TraceContext.merge(parentTrace, forkCtx);
            }
        }

        st.promptTokens += child.getPromptTokens() == null ? 0 : child.getPromptTokens();
        st.completionTokens += child.getCompletionTokens() == null ? 0 : child.getCompletionTokens();
        List<NodeRunVO> children = child.getNodeRuns() == null ? List.of() : child.getNodeRuns();
        String childText = child.getOutputText() == null ? "" : child.getOutputText();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", childText);
        out.put("answer", childText);
        out.put("runId", child.getId());
        out.put("status", child.getStatus());
        out.put("workflowName", target.getName());
        out.put("workflowCode", target.getCode());
        if (!STATUS_SUCCESS.equals(child.getStatus())) {
            String msg = "子工作流「" + target.getName() + "」执行失败：" + child.getErrorMsg();
            throw new ContainerFailure(msg, children, null);
        }
        String summary = "子工作流「" + target.getName() + "」执行成功，输出 " + childText.length() + " 字";
        return new NodeResult(out, summary, childText, missing, children, null);
    }

    /** 在独立 ExecState 中执行容器子流程（返回子流程输出 / 明细 / 失败原因，不抛出业务异常；审批中断信号向上抛出） */
    private SubExec runSubGraph(WorkflowDef wf, WorkflowGraph.GraphNode container, WorkflowGraph sub,
                                ExecState parentSt, String question, Map<String, Map<String, Object>> extraCtx,
                                String pathPrefix) {
        long t0 = System.currentTimeMillis();
        SubExec out = new SubExec();
        Map<String, WorkflowGraph.GraphNode> subMap = new LinkedHashMap<>();
        for (WorkflowGraph.GraphNode x : sub.getNodes()) {
            subMap.put(x.getId(), x);
        }
        List<String> order = topoOrder(sub);
        if (order == null) {
            throw new BizException("节点「" + displayName(container) + "」的子流程存在循环连线");
        }
        ExecState child = new ExecState();
        child.ctx.putAll(parentSt.ctx);
        if (extraCtx != null) {
            child.ctx.putAll(extraCtx);
        }
        child.modelCalls = parentSt.modelCalls;
        child.pathPrefix = pathPrefix == null ? "" : pathPrefix;
        child.elapsedBase = parentSt.elapsedBase;
        child.memo = parentSt.memo;
        try {
            ExecOutcome oc = executeNodes(wf, sub, subMap, order, child, question, 0, null);
            out.error = oc.runError != null;
            out.errorMsg = oc.runError;
            out.text = oc.outputText();
        } catch (InterruptSignal sig) {
            throw sig;
        } catch (BizException e) {
            out.error = true;
            out.errorMsg = e.getMessage();
        } catch (Exception e) {
            log.warn("workflow sub graph {} ({}) failed: {}", container.getId(), displayName(container), e.toString());
            out.error = true;
            out.errorMsg = throwableMsg(e);
        }
        out.runs = new ArrayList<>(child.runs.values());
        out.ctx = child.ctx;
        out.promptTokens = child.promptTokens;
        out.completionTokens = child.completionTokens;
        out.durationMs = Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - t0);
        return out;
    }

    private boolean evalRuleSet(String logic, List<Map<String, Object>> rules,
                                Map<String, Map<String, Object>> ctx, List<String> missing) {
        boolean result = !LOGIC_OR.equals(logic);
        for (Map<String, Object> rule : rules) {
            Render rl = render(str(rule.get("left")), ctx);
            Render rr = render(str(rule.get("right")), ctx);
            missing.addAll(rl.missing());
            missing.addAll(rr.missing());
            String op = operatorOf(rule.get("operator"));
            boolean ok = evalCondition(op, rl.text(), rr.text());
            result = LOGIC_OR.equals(logic) ? (result || ok) : (result && ok);
        }
        return result;
    }

    private List<Object> resolveItems(WorkflowGraph.GraphNode n, Object raw, Map<String, Map<String, Object>> ctx) {
        String who = "循环节点「" + displayName(n) + "」";
        if (raw instanceof Collection<?> c) {
            List<Object> out = new ArrayList<>();
            for (Object o : c) {
                if (o instanceof String s && s.contains("{{")) {
                    out.add(render(s, ctx).text());
                } else {
                    out.add(o);
                }
            }
            return out;
        }
        if (!(raw instanceof String tpl) || tpl.trim().isEmpty()) {
            return new ArrayList<>();
        }
        String t = tpl.trim();
        java.util.regex.Matcher m = VAR.matcher(t);
        if (m.matches()) {
            Object v = resolvePath(ctx, m.group(1), m.group(2).substring(1));
            if (v == null) {
                throw new BizException(who + "的迭代项变量无法解析：" + t);
            }
            if (v instanceof Collection<?> c) {
                return new ArrayList<>(c);
            }
            return parseItemsText(String.valueOf(v));
        }
        Render r = render(t, ctx);
        if (!r.missing().isEmpty()) {
            throw new BizException(who + "的迭代项变量无法解析：" + String.join("、", r.missing()));
        }
        return parseItemsText(r.text());
    }

    private List<Object> parseItemsText(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) {
            return new ArrayList<>();
        }
        if (t.startsWith("[")) {
            try {
                List<Object> list = om.readValue(t, new TypeReference<List<Object>>() {});
                if (list != null) {
                    return new ArrayList<>(list);
                }
            } catch (Exception ignored) {
                // 非 JSON 数组时按行拆分
            }
        }
        List<Object> out = new ArrayList<>();
        for (String line : t.split("\\r?\\n")) {
            String s = line.trim();
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }

    private static String throwableMsg(Throwable t) {
        if (t == null) {
            return "未知错误";
        }
        if (t instanceof BizException) {
            return t.getMessage();
        }
        return "执行异常：" + t.getClass().getSimpleName() + (t.getMessage() == null ? "" : " " + t.getMessage());
    }

    private static class BranchMeta {
        String key;
        String label;
        WorkflowGraph sub;
    }

    private static class BranchExec {
        final String key;
        final SubExec se;
        final TraceContext.Ctx trace;
        final SuspendSignal paused;
        final RejectSignal rejected;

        BranchExec(String key, SubExec se, TraceContext.Ctx trace, SuspendSignal paused, RejectSignal rejected) {
            this.key = key;
            this.se = se;
            this.trace = trace;
            this.paused = paused;
            this.rejected = rejected;
        }
    }

    private static class SubExec {
        boolean error;
        String errorMsg;
        String text;
        List<NodeRunVO> runs = new ArrayList<>();
        Map<String, Map<String, Object>> ctx = new HashMap<>();
        int promptTokens;
        int completionTokens;
        long durationMs;

        SubExec() {
        }

        SubExec(String errorMsg) {
            this.error = true;
            this.errorMsg = errorMsg;
        }
    }

    /** 容器节点失败时携带已产生的子执行明细，便于运行记录里定位失败轮次/分支 */
    private static class ContainerFailure extends BizException {
        final List<NodeRunVO> children;
        final Integer iterations;

        ContainerFailure(String message, List<NodeRunVO> children, Integer iterations) {
            super(message);
            this.children = children;
            this.iterations = iterations;
        }
    }

    private NodeResult execCondition(WorkflowGraph.GraphNode n, ExecState st) {
        Map<String, Object> cfg = cfg(n);
        String logic = parseLogic(cfg.get("logic"));
        List<Map<String, Object>> rules = conditionRules(cfg);
        if (rules.isEmpty()) {
            throw new BizException("未配置判断条件");
        }
        List<String> missing = new ArrayList<>();
        List<Map<String, Object>> evals = new ArrayList<>();
        int passed = 0;
        boolean result = LOGIC_OR.equals(logic) ? false : true;
        String firstLeft = "";
        String firstOp = "";
        for (Map<String, Object> rule : rules) {
            Render rl = render(str(rule.get("left")), st.ctx);
            Render rr = render(str(rule.get("right")), st.ctx);
            missing.addAll(rl.missing());
            missing.addAll(rr.missing());
            String op = operatorOf(rule.get("operator"));
            boolean ok = evalCondition(op, rl.text(), rr.text());
            if (ok) {
                passed++;
            }
            result = LOGIC_OR.equals(logic) ? (result || ok) : (result && ok);
            if (evals.isEmpty()) {
                firstLeft = rl.text();
                firstOp = op;
            }
            Map<String, Object> ev = new LinkedHashMap<>();
            ev.put("left", rl.text());
            ev.put("operator", op);
            ev.put("right", rr.text());
            ev.put("pass", ok);
            evals.add(ev);
        }
        String branch = result ? "true" : "false";
        String summary;
        if (rules.size() == 1) {
            summary = (result ? "条件成立 → 走「是」分支" : "条件不成立 → 走「否」分支")
                    + "（" + firstOp + "，判断值：" + abbreviate(firstLeft, 40) + "）";
        } else {
            summary = (result ? "条件成立 → 走「是」分支" : "条件不成立 → 走「否」分支")
                    + "（" + (LOGIC_OR.equals(logic) ? "满足任一" : "全部满足")
                    + "，" + passed + "/" + rules.size() + " 条满足）";
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("branch", branch);
        out.put("result", result);
        out.put("logic", logic);
        out.put("passed", passed);
        out.put("total", rules.size());
        out.put("rules", evals);
        out.put("left", firstLeft);
        out.put("right", evals.isEmpty() ? "" : evals.get(0).get("right"));
        return new NodeResult(out, summary, summary, missing);
    }

    /** 条件节点规则列表：优先 rules 数组（多条件组合）；旧版单条件配置 left/operator/right 自动兼容为一条规则 */
    private List<Map<String, Object>> conditionRules(Map<String, Object> cfg) {
        List<Map<String, Object>> out = new ArrayList<>();
        Object raw = cfg.get("rules");
        if (raw instanceof Collection<?> c) {
            for (Object item : c) {
                if (item instanceof Map<?, ?> m) {
                    out.add(mapOf(m));
                }
            }
        }
        if (out.isEmpty() && StringUtils.hasText(str(cfg.get("left")))) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("left", cfg.get("left"));
            r.put("operator", cfg.get("operator"));
            r.put("right", cfg.get("right"));
            out.add(r);
        }
        return out;
    }

    private static String parseLogic(Object o) {
        if (o == null || !StringUtils.hasText(String.valueOf(o))) {
            return LOGIC_AND;
        }
        String s = String.valueOf(o).trim().toUpperCase(Locale.ROOT);
        if (LOGIC_AND.equals(s) || LOGIC_OR.equals(s)) {
            return s;
        }
        throw new BizException("条件组合逻辑不支持：" + o + "（仅支持 AND / OR）");
    }

    private static String operatorOf(Object o) {
        String s = str(o).trim().toUpperCase(Locale.ROOT);
        return s.isEmpty() ? "CONTAINS" : s;
    }

    private boolean evalCondition(String op, String left, String right) {
        String l = left == null ? "" : left;
        String r = right == null ? "" : right;
        switch (op) {
            case "CONTAINS":
                return l.contains(r);
            case "NOT_CONTAINS":
                return !l.contains(r);
            case "EQUALS":
                return l.trim().equals(r.trim());
            case "NOT_EQUALS":
                return !l.trim().equals(r.trim());
            case "EMPTY":
                return l.trim().isEmpty();
            case "NOT_EMPTY":
                return !l.trim().isEmpty();
            case "GT":
            case "GTE":
            case "LT":
            case "LTE": {
                BigDecimal a;
                BigDecimal b;
                try {
                    a = new BigDecimal(l.trim());
                    b = new BigDecimal(r.trim());
                } catch (Exception e) {
                    throw new BizException("条件比较失败：判断值「" + abbreviate(l, 30)
                            + "」与对比值「" + abbreviate(r, 30) + "」需为数字");
                }
                int c = a.compareTo(b);
                return switch (op) {
                    case "GT" -> c > 0;
                    case "GTE" -> c >= 0;
                    case "LT" -> c < 0;
                    default -> c <= 0;
                };
            }
            default:
                throw new BizException("不支持的运算符：" + op);
        }
    }

    private NodeResult execOutput(WorkflowGraph.GraphNode n, WorkflowGraph g, List<String> order, ExecState st) {
        Map<String, Object> cfg = cfg(n);
        Render r = render(str(cfg.get("template")), st.ctx);
        String text = r.text().trim();
        List<String> missing = new ArrayList<>(r.missing());
        if (text.isEmpty()) {
            // 未配置模板时兜底：取上游最近一个已执行成功的 llm / kb / ont / tool 节点文本
            Set<String> anc = ancestors(n.getId(), g);
            for (int i = order.size() - 1; i >= 0; i--) {
                String nid = order.get(i);
                if (!anc.contains(nid)) {
                    continue;
                }
                WorkflowGraph.GraphNode up = nodeById(g, nid);
                if (up == null) {
                    continue;
                }
                if (NODE_LLM.equals(up.getType()) || NODE_KB.equals(up.getType())
                        || NODE_ONT.equals(up.getType()) || NODE_TOOL.equals(up.getType())) {
                    NodeRunVO ur = st.runs.get(nid);
                    Map<String, Object> uo = st.ctx.get(nid);
                    String t = uo == null ? "" : str(uo.get("text"));
                    if (ur != null && STATUS_SUCCESS.equals(ur.getStatus()) && !t.isBlank()) {
                        text = t;
                        break;
                    }
                }
            }
        }
        if (text.isEmpty()) {
            throw new BizException("没有可输出的内容（请配置输出模板，如 {{llm_1.text}}）");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", text);
        return new NodeResult(out, "输出 " + text.length() + " 字", text, missing);
    }

    // ==================== 辅助：模板渲染 / 格式整理 ====================

    private record Render(String text, List<String> missing) {}

    private record NodeResult(Map<String, Object> out, String summary, String outputText, List<String> missing,
                              List<NodeRunVO> children, Integer iterations) {
        NodeResult(Map<String, Object> out, String summary, String outputText, List<String> missing) {
            this(out, summary, outputText, missing, null, null);
        }
    }

    private Render render(String tpl, Map<String, Map<String, Object>> ctx) {
        if (tpl == null || tpl.isEmpty()) {
            return new Render("", List.of());
        }
        java.util.regex.Matcher m = VAR.matcher(tpl);
        StringBuilder sb = new StringBuilder();
        List<String> missing = new ArrayList<>();
        while (m.find()) {
            String nodeId = m.group(1);
            String path = m.group(2).substring(1);
            Object v = resolvePath(ctx, nodeId, path);
            if (v == null) {
                missing.add(m.group());
                m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group()));
                continue;
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(stringify(v)));
        }
        m.appendTail(sb);
        return new Render(sb.toString(), missing);
    }

    /** 按 {{节点.字段[.子字段...]}} 逐层取值；任一层缺失或为 null 返回 null */
    private Object resolvePath(Map<String, Map<String, Object>> ctx, String nodeId, String path) {
        Object cur = ctx.get(nodeId);
        if (!(cur instanceof Map<?, ?>)) {
            return null;
        }
        for (String seg : path.split("\\.")) {
            if (!(cur instanceof Map<?, ?> m) || !m.containsKey(seg)) {
                return null;
            }
            cur = m.get(seg);
            if (cur == null) {
                return null;
            }
        }
        return cur;
    }

    private String stringify(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof String sv) {
            return sv;
        }
        if (v instanceof Number || v instanceof Boolean) {
            return String.valueOf(v);
        }
        try {
            return om.writeValueAsString(v);
        } catch (Exception e) {
            return String.valueOf(v);
        }
    }

    private String formatKbText(List<SearchHitVO> hits) {
        if (hits == null || hits.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【参考资料】（知识库检索结果，引用时请在句末标注 [n]）\n");
        for (int i = 0; i < hits.size(); i++) {
            SearchHitVO h = hits.get(i);
            String content = h.getContent() == null ? "" : h.getContent();
            if (content.length() > MAX_KB_CHUNK_CHARS) {
                content = content.substring(0, MAX_KB_CHUNK_CHARS) + "…（后文略）";
            }
            sb.append('[').append(i + 1).append(']');
            if (StringUtils.hasText(h.getDocName())) {
                sb.append("《").append(h.getDocName()).append("》");
            }
            if (StringUtils.hasText(h.getSection())) {
                sb.append(" · ").append(h.getSection());
            }
            sb.append("（第 ").append(h.getSeq() == null ? "?" : h.getSeq()).append(" 片");
            if ("TABLE".equals(h.getChunkType())) {
                sb.append("，表格");
            }
            sb.append("）\n").append(content).append("\n\n");
        }
        return sb.toString().trim();
    }

    private String formatOntText(OntFacts facts) {
        if (facts == null) {
            return "";
        }
        List<OntInstanceFact> ins = facts.getInstances() == null ? List.of() : facts.getInstances();
        List<OntEdgeFact> eds = facts.getEdges() == null ? List.of() : facts.getEdges();
        if (ins.isEmpty() && eds.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【本体知识】（来自本体域「")
                .append(facts.getDomainName() == null ? "" : facts.getDomainName())
                .append("」，引用时直接写实体与关系名称）\n");
        if (!ins.isEmpty()) {
            sb.append("实体：\n");
            boolean multiDomain = facts.getDomainIds() != null && facts.getDomainIds().size() > 1;
            for (OntInstanceFact f : ins) {
                sb.append("- [").append(f.getTypeName()).append("] ").append(f.getName());
                if (multiDomain && StringUtils.hasText(f.getDomainName())) {
                    sb.append("（域：").append(f.getDomainName()).append("）");
                }
                if (f.getProps() != null && !f.getProps().isEmpty()) {
                    sb.append("（");
                    boolean first = true;
                    for (Map.Entry<String, Object> en : f.getProps().entrySet()) {
                        if (!first) {
                            sb.append("；");
                        }
                        first = false;
                        sb.append(en.getKey()).append("：").append(en.getValue());
                    }
                    sb.append("）");
                }
                sb.append('\n');
            }
        }
        if (!eds.isEmpty()) {
            sb.append("关系：\n");
            for (OntEdgeFact e : eds) {
                sb.append("- [").append(e.getSrcTypeName()).append("] ").append(e.getSrcName())
                        .append(" --[").append(e.getRelationName()).append("]--> ")
                        .append("[").append(e.getDstTypeName()).append("] ").append(e.getDstName())
                        .append('\n');
            }
        }
        return sb.toString().trim();
    }

    private Set<String> ancestors(String nodeId, WorkflowGraph g) {
        Map<String, List<String>> rev = new HashMap<>();
        for (WorkflowGraph.GraphEdge e : g.getEdges()) {
            rev.computeIfAbsent(e.getTarget(), k -> new ArrayList<>()).add(e.getSource());
        }
        Set<String> out = new HashSet<>();
        Deque<String> q = new ArrayDeque<>(rev.getOrDefault(nodeId, List.of()));
        while (!q.isEmpty()) {
            String cur = q.poll();
            if (out.add(cur)) {
                q.addAll(rev.getOrDefault(cur, List.of()));
            }
        }
        return out;
    }

    private WorkflowGraph.GraphNode nodeById(WorkflowGraph g, String id) {
        for (WorkflowGraph.GraphNode n : g.getNodes()) {
            if (n.getId().equals(id)) {
                return n;
            }
        }
        return null;
    }

    private Object coerce(String value, String type, String paramName) {
        String t = type == null ? "string" : type.trim().toLowerCase(Locale.ROOT);
        String v = value == null ? "" : value.trim();
        try {
            return switch (t) {
                case "integer" -> v.isEmpty() ? null : Long.parseLong(v);
                case "number" -> v.isEmpty() ? null : new BigDecimal(v);
                case "boolean" -> v.isEmpty() ? null : Boolean.parseBoolean(v);
                default -> value == null ? "" : value;
            };
        } catch (Exception e) {
            throw new BizException("工具参数「" + paramName + "」的值「" + abbreviate(v, 30)
                    + "」不是有效的 " + t);
        }
    }

    // ==================== VO 组装 ====================

    public WorkflowRunVO toRunVO(WorkflowRun r) {
        WorkflowRunVO vo = new WorkflowRunVO();
        if (r == null) {
            return vo;
        }
        vo.setId(r.getId());
        vo.setWorkflowId(r.getWorkflowId());
        vo.setWorkflowName(r.getWorkflowName());
        vo.setSource(r.getSource());
        vo.setInputJson(r.getInputJson());
        vo.setOutputText(r.getOutputText());
        vo.setStatus(r.getStatus());
        vo.setCurrentNode(r.getCurrentNode());
        vo.setErrorMsg(r.getErrorMsg());
        vo.setDurationMs(r.getDurationMs());
        vo.setPromptTokens(r.getPromptTokens());
        vo.setCompletionTokens(r.getCompletionTokens());
        vo.setUserId(r.getUserId());
        vo.setCreatedAt(r.getCreatedAt());
        vo.setQuestion(extractQuestion(r.getInputJson()));
        vo.setNodeRuns(parseNodeRuns(r.getNodeRunsJson()));
        return vo;
    }

    private String extractQuestion(String inputJson) {
        if (!StringUtils.hasText(inputJson)) {
            return null;
        }
        try {
            Map<String, Object> m = om.readValue(inputJson, new TypeReference<LinkedHashMap<String, Object>>() {});
            Object q = m == null ? null : m.get("question");
            return q == null ? null : String.valueOf(q);
        } catch (Exception e) {
            return null;
        }
    }

    private List<NodeRunVO> parseNodeRuns(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            List<NodeRunVO> list = om.readValue(json, new TypeReference<List<NodeRunVO>>() {});
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    // ==================== 小工具 ====================

    private NodeRunVO newNodeRun(WorkflowGraph.GraphNode n, String status) {
        NodeRunVO v = new NodeRunVO();
        v.setNodeId(n.getId());
        v.setType(n.getType());
        v.setLabel(displayName(n));
        v.setStatus(status);
        return v;
    }

    private NodeRunVO newNodeRun(WorkflowGraph.GraphNode n, String status, String error, int durationMs) {
        NodeRunVO v = newNodeRun(n, status);
        v.setError(error);
        v.setSummary("执行失败：" + abbreviate(error, 80));
        v.setDurationMs(durationMs);
        return v;
    }

    private static String displayName(WorkflowGraph.GraphNode n) {
        if (n == null) {
            return "";
        }
        if (StringUtils.hasText(n.getLabel())) {
            return n.getLabel().trim();
        }
        return StringUtils.hasText(n.getId()) ? n.getId() : n.getType();
    }

    private static String normalizeHandle(String h) {
        if (h == null) {
            return null;
        }
        String s = h.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || "null".equals(s)) {
            return null;
        }
        return s;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cfg(WorkflowGraph.GraphNode n) {
        return n == null || n.getConfig() == null ? Map.of() : n.getConfig();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapOf(Object o) {
        if (o instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> en : m.entrySet()) {
                if (en.getKey() != null) {
                    out.put(String.valueOf(en.getKey()), en.getValue());
                }
            }
            return out;
        }
        return Map.of();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String str(Object o, String def) {
        if (o == null) {
            return def;
        }
        String s = String.valueOf(o);
        return s.isEmpty() ? def : s;
    }

    private static Long parseLong(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        if (o == null) {
            return null;
        }
        String s = String.valueOf(o).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(s);
        } catch (Exception e) {
            return null;
        }
    }

    private static List<Long> parseLongList(Object o) {
        List<Long> out = new ArrayList<>();
        if (o instanceof Collection<?> c) {
            for (Object item : c) {
                Long v = parseLong(item);
                if (v != null && !out.contains(v)) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    private static int clampInt(Object o, int def, int min, int max) {
        int v = def;
        if (o instanceof Number n) {
            v = n.intValue();
        } else if (o != null) {
            try {
                v = Integer.parseInt(String.valueOf(o).trim());
            } catch (Exception ignored) {
                v = def;
            }
        }
        return Math.max(min, Math.min(max, v));
    }

    private static String abbreviate(String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= max ? t : t.substring(0, max) + "…";
    }

    private static String limitText(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, max) + "…（已截断）";
    }

    private static class ExecState {
        final Map<String, Map<String, Object>> ctx = new HashMap<>();
        final Map<String, NodeRunVO> runs = new LinkedHashMap<>();
        final List<String> outputs = new ArrayList<>();
        int promptTokens;
        int completionTokens;
        /** 模型调用次数计数（并行分支共享同一个计数器，限制单次 run 的调用量） */
        AtomicInteger modelCalls = new AtomicInteger();
        /** 当前层节点路径前缀（顶层空；循环轮次 "lp_1#2/"；并行分支 "par_1#b1/"） */
        String pathPrefix = "";
        /** 断点续跑时各容器帧已累计耗时（key=帧路径，如 lp_1 / lp_1#2 / par_1#b1） */
        Map<String, Long> elapsedBase = new HashMap<>();
        /** 断点重放记忆（同一运行跨层 / 跨并行分支共享） */
        Memo memo = new Memo();
    }

    private static class Memo {
        final Map<String, MemoEntry> entries = new ConcurrentHashMap<>();
        final Map<String, ApprovalDecision> decisions = new ConcurrentHashMap<>();
    }
}
