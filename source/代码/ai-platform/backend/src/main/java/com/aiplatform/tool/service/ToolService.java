package com.aiplatform.tool.service;

import com.aiplatform.agent.dto.ChatReq;
import com.aiplatform.agent.dto.ChatVO;
import com.aiplatform.agent.entity.Agent;
import com.aiplatform.agent.mapper.AgentMapper;
import com.aiplatform.agent.service.AgentChatService;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.dto.SearchHitVO;
import com.aiplatform.knowledge.dto.SearchReq;
import com.aiplatform.knowledge.entity.KbBase;
import com.aiplatform.knowledge.service.KbService;
import com.aiplatform.mcp.entity.McpServer;
import com.aiplatform.mcp.mapper.McpServerMapper;
import com.aiplatform.mcp.service.McpClient;
import com.aiplatform.mcp.service.McpServerService;
import com.aiplatform.ontology.entity.Domain;
import com.aiplatform.ontology.entity.OntEdge;
import com.aiplatform.ontology.entity.OntInstance;
import com.aiplatform.ontology.entity.ObjectType;
import com.aiplatform.ontology.entity.RelationType;
import com.aiplatform.ontology.mapper.DomainMapper;
import com.aiplatform.ontology.service.DsCrypto;
import com.aiplatform.ontology.service.OntologyService;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.mapper.SysOrgMapper;
import com.aiplatform.system.service.SysOrgService;
import com.aiplatform.tool.dto.*;
import com.aiplatform.tool.entity.ToolCallLog;
import com.aiplatform.tool.entity.ToolDef;
import com.aiplatform.tool.mapper.ToolCallLogMapper;
import com.aiplatform.tool.mapper.ToolDefMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

/**
 * M3 工具：内置工具（kb_search / ont_search）+ 配置化 HTTP 工具 + MCP 服务同步工具（type=MCP）；执行、日志与调用快照。
 * HTTP 工具仅允许 http/https、默认拦截内网/回环地址（SSRF 防护，见 ToolHttpGuard）；不跟随重定向；
 * 请求头值 AES-GCM 加密存储；单次 8s 超时、响应与结果均截断，避免拖垮对话。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ToolService {

    public static final String TYPE_BUILTIN = "BUILTIN";
    public static final String TYPE_HTTP = "HTTP";
    public static final String TYPE_MCP = "MCP";
    /** 智能体作为工具：调用另一个智能体对话，防递归调用 */
    public static final String TYPE_AGENT = "AGENT";
    public static final String CODE_KB_SEARCH = "kb_search";
    public static final String CODE_ONT_SEARCH = "ont_search";

    public static final String STATUS_OK = "SUCCESS";
    public static final String STATUS_ERROR = "ERROR";

    /** 工具调用触发来源 */
    public static final String TRIGGER_AUTO = "AUTO";
    public static final String TRIGGER_MANUAL = "MANUAL";
    public static final String TRIGGER_TEST = "TEST";
    public static final String TRIGGER_WORKFLOW = "WORKFLOW";

    private static final String CODE_REGEX = "^[a-zA-Z][a-zA-Z0-9_]{1,39}$";
    private static final String PARAM_REGEX = "^[a-zA-Z_][a-zA-Z0-9_]{0,39}$";
    private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
    private static final Set<String> PARAM_TYPES = Set.of("string", "integer", "number", "boolean");
    private static final int MAX_HEADERS = 20;
    private static final int MAX_PARAMS = 20;
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final int MAX_RESULT_CHARS = 4000;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(8);
    /** HTTP 工具请求头密文前缀（AES-GCM，密钥见 DsCrypto）；无前缀视为历史明文，下次保存时自动加密 */
    private static final String ENC_PREFIX = "enc:v1:";
    private static final String MASKED_VALUE = "••••••••";
    /** 智能体作为工具：最大递归深度（防止 A→B→A 互相调用拖拽模型） */
    private static final int MAX_AGENT_TOOL_DEPTH = 3;
    /** 当前线程正在执行的智能体 id 栈（AGENT 工具递归防护，InheritableThreadLocal 兼容线程池） */
    private static final InheritableThreadLocal<Deque<Long>> AGENT_STACK = new InheritableThreadLocal<>() {
        @Override
        protected Deque<Long> initialValue() {
            return new java.util.concurrent.ConcurrentLinkedDeque<>();
        }
    };

    private final ToolDefMapper toolMapper;
    private final ToolCallLogMapper logMapper;
    private final AgentMapper agentMapper;
    private final KbService kbService;
    private final OntologyService ontologyService;
    private final DomainMapper domainMapper;
    private final SysOrgMapper orgMapper;
    private final SysOrgService orgService;
    private final DsCrypto dsCrypto;
    private final ToolHttpGuard httpGuard;
    private final McpServerMapper mcpServerMapper;
    private final McpServerService mcpServerService;
    private final McpClient mcpClient;
    /** @Lazy 字段注入破循环：AgentChatService → ToolService → AgentChatService */
    @Lazy
    @Autowired
    private AgentChatService agentChatService;
    private final ObjectMapper om;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public static class HttpConfig {
        public String url;
        public String method;
        public List<ToolHeader> headers;
    }

    /** MCP 工具配置（config_json）：{serverId, remoteName, inputSchema} */
    public static class McpConfig {
        public Long serverId;
        public String remoteName;
        public Map<String, Object> inputSchema;
    }

    // ==================== 工具配置管理 ====================

    public List<ToolVO> list() {
        LoginUser cur = UserContext.require();
        Set<Long> visible = visibleOrgIds(cur);
        List<ToolVO> out = new ArrayList<>();
        for (ToolDef t : toolMapper.listAll()) {
            if (canSee(t, cur, visible)) {
                out.add(toVO(t));
            }
        }
        return out;
    }

    public List<Map<String, Object>> enabledVisibleOptions() {
        LoginUser cur = UserContext.require();
        Set<Long> visible = visibleOrgIds(cur);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ToolDef t : toolMapper.listAll()) {
            if (!Integer.valueOf(1).equals(t.getStatus()) || !canSee(t, cur, visible)) {
                continue;
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", t.getId());
            o.put("code", t.getCode());
            o.put("name", t.getName());
            o.put("type", t.getType());
            o.put("description", t.getDescription());
            out.add(o);
        }
        return out;
    }

    @Transactional
    public ToolVO create(ToolReq req) {
        LoginUser cur = UserContext.require();
        if (req == null) {
            throw new BizException("缺少工具配置");
        }
        if (TYPE_BUILTIN.equalsIgnoreCase(req.getType())) {
            throw new BizException("内置工具由系统提供，不支持新建");
        }
        if (TYPE_MCP.equalsIgnoreCase(req.getType())) {
            throw new BizException("MCP 工具由「MCP 服务」同步生成，请在 MCP 服务中配置并同步");
        }
        boolean agentTool = TYPE_AGENT.equalsIgnoreCase(req.getType());
        ToolDef t = new ToolDef();
        t.setType(agentTool ? TYPE_AGENT : TYPE_HTTP);
        t.setOrgId(req.getOrgId() != null ? req.getOrgId() : cur.getOrgId());
        if (agentTool) {
            applyAgent(t, req);
        } else {
            applyHttp(t, req, null);
        }
        if (t.getOrgId() == null) {
            throw new BizException("请选择所属组织");
        }
        Set<Long> visible = visibleOrgIds(cur);
        if (visible != null && !visible.contains(t.getOrgId())) {
            throw new BizException("只能把工具建在自己的组织范围内");
        }
        if (orgMapper.get(t.getOrgId()) == null) {
            throw new BizException("所属组织不存在");
        }
        if (toolMapper.getByCode(t.getCode()) != null) {
            throw new BizException("工具编码已存在：" + t.getCode());
        }
        t.setCreatedBy(cur.getUserId());
        toolMapper.insert(t);
        return toVO(toolMapper.get(t.getId()));
    }

    @Transactional
    public ToolVO update(Long id, ToolReq req) {
        ToolDef old = requireVisibleTool(id);
        if (req == null) {
            throw new BizException("缺少工具配置");
        }
        ToolDef t = new ToolDef();
        t.setId(id);
        t.setOrgId(old.getOrgId());
        t.setType(old.getType());
        t.setCode(old.getCode());
        t.setConfigJson(old.getConfigJson());
        t.setParamsJson(old.getParamsJson());
        t.setServerId(old.getServerId());
        t.setRemoteName(old.getRemoteName());
        t.setCreatedBy(old.getCreatedBy());
        if (TYPE_BUILTIN.equals(old.getType()) || TYPE_MCP.equals(old.getType())) {
            applyBuiltinEditable(t, req);
        } else if (TYPE_AGENT.equals(old.getType())) {
            applyAgent(t, req, old);
            if (!old.getCode().equals(t.getCode())) {
                ToolDef same = toolMapper.getByCode(t.getCode());
                if (same != null && !same.getId().equals(id)) {
                    throw new BizException("工具编码已存在：" + t.getCode());
                }
            }
        } else {
            applyHttp(t, req, old);
            if (!old.getCode().equals(t.getCode())) {
                ToolDef same = toolMapper.getByCode(t.getCode());
                if (same != null && !same.getId().equals(id)) {
                    throw new BizException("工具编码已存在：" + t.getCode());
                }
            }
        }
        toolMapper.update(t);
        return toVO(toolMapper.get(id));
    }

    @Transactional
    public void delete(Long id) {
        ToolDef old = requireVisibleTool(id);
        if (TYPE_BUILTIN.equals(old.getType())) {
            throw new BizException("内置工具不可删除，可停用");
        }
        toolMapper.delete(id);
        // 解除智能体绑定（不动智能体其他配置）
        for (Agent a : agentMapper.listAll()) {
            List<Long> ids = parseIds(a.getToolIds());
            if (ids.remove(id)) {
                agentMapper.updateToolIds(a.getId(), ids.isEmpty() ? null : writeJson(ids));
            }
        }
    }

    public List<ToolCallLogVO> listLogs(Long toolId, Integer limit) {
        LoginUser cur = UserContext.require();
        int lim = limit == null ? 100 : Math.max(1, Math.min(limit, 200));
        Set<Long> visible = visibleOrgIds(cur);
        List<ToolCallLogVO> out = new ArrayList<>();
        for (ToolCallLogVO v : logMapper.listLogs(toolId, lim)) {
            boolean mine = Objects.equals(v.getUserId(), cur.getUserId());
            ToolDef t = toolId != null ? toolMapper.get(toolId) : toolMapper.get(v.getToolId());
            boolean ok = visible == null || mine || (t != null && canSee(t, cur, visible));
            if (ok) {
                out.add(v);
            }
        }
        return out;
    }

    public void deleteLogsByAgent(Long agentId) {
        logMapper.deleteByAgent(agentId);
    }

    public void deleteLogsByConversation(Long conversationId) {
        logMapper.deleteByConversation(conversationId);
    }

    public ToolDef getById(Long id) {
        return id == null ? null : toolMapper.get(id);
    }

    public ToolDef requireVisibleTool(Long id) {
        LoginUser cur = UserContext.require();
        if (id == null) {
            throw new BizException("请先选择工具");
        }
        ToolDef t = toolMapper.get(id);
        if (t == null) {
            throw new BizException("工具不存在");
        }
        if (!canSee(t, cur, visibleOrgIds(cur))) {
            throw new BizException("无权访问该工具");
        }
        return t;
    }

    public ToolDef requireEnabledTool(Long id) {
        ToolDef t = toolMapper.get(id);
        if (t == null) {
            throw new BizException("绑定的工具不存在（id=" + id + "）");
        }
        if (!Integer.valueOf(1).equals(t.getStatus())) {
            throw new BizException("绑定的工具「" + t.getName() + "」已停用");
        }
        return t;
    }

    /** 校验工具可用于绑定（存在、启用、可见） */
    public ToolDef requireBindableTool(Long id) {
        LoginUser cur = UserContext.require();
        ToolDef t = requireEnabledTool(id);
        if (!canSee(t, cur, visibleOrgIds(cur))) {
            throw new BizException("无权绑定工具「" + t.getName() + "」");
        }
        return t;
    }

    // ==================== 测试 / 对话执行 ====================

    /** 页面测试调用：允许没有智能体上下文（kb_search 查全部可见库；ont_search 需传 domainId） */
    public ToolCallFact test(Long id, ToolTestReq req) {
        ToolDef def = requireVisibleTool(id);
        LoginUser cur = UserContext.require();
        return doExecute(def, req == null || req.getArgs() == null ? new LinkedHashMap<>() : req.getArgs(),
                null, null, cur, TRIGGER_TEST);
    }

    /** 智能体对话中的工具调用（triggerSource：AUTO 模型自动决定 / MANUAL 人工引用强制调用） */
    public ToolCallFact executeForChat(ToolDef def, Map<String, Object> args, Agent agent, Long conversationId,
                                       String triggerSource) {
        LoginUser cur = UserContext.require();
        return doExecute(def, args == null ? new LinkedHashMap<>() : args, agent, conversationId, cur,
                StringUtils.hasText(triggerSource) ? triggerSource : TRIGGER_AUTO);
    }

    /** 工作流工具节点调用（无智能体 / 会话上下文，日志 trigger_source=WORKFLOW） */
    public ToolCallFact executeForWorkflow(ToolDef def, Map<String, Object> args) {
        LoginUser cur = UserContext.require();
        return doExecute(def, args == null ? new LinkedHashMap<>() : args, null, null, cur, TRIGGER_WORKFLOW);
    }

    private ToolCallFact doExecute(ToolDef def, Map<String, Object> args, Agent agent, Long conversationId, LoginUser cur,
                                   String triggerSource) {
        ToolCallFact fact = new ToolCallFact();
        fact.setToolId(def.getId());
        fact.setToolCode(def.getCode());
        fact.setToolName(def.getName());
        fact.setTriggerSource(triggerSource);
        Map<String, Object> safeArgs = args == null ? new LinkedHashMap<>() : new LinkedHashMap<>(args);
        fact.setArgs(safeArgs);
        long start = System.currentTimeMillis();
        try {
            String text;
            if (TYPE_BUILTIN.equals(def.getType())) {
                text = executeBuiltin(def, safeArgs, agent);
            } else if (TYPE_MCP.equals(def.getType())) {
                text = executeMcp(def, safeArgs);
            } else if (TYPE_AGENT.equals(def.getType())) {
                text = executeAgent(def, safeArgs);
            } else {
                text = executeHttp(def, safeArgs);
            }
            if (text == null || text.isBlank()) {
                text = "（工具返回空结果）";
            }
            if (text.length() > MAX_RESULT_CHARS) {
                text = text.substring(0, MAX_RESULT_CHARS) + "…（结果过长已截断）";
            }
            fact.setResult(text);
            fact.setStatus(STATUS_OK);
        } catch (BizException e) {
            fact.setStatus(STATUS_ERROR);
            fact.setErrorMsg(limit(e.getMessage(), 500));
        } catch (Exception e) {
            log.warn("tool {} execute failed: {}", def.getCode(), e.toString());
            fact.setStatus(STATUS_ERROR);
            fact.setErrorMsg(limit("调用失败：" + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " " + e.getMessage()), 500));
        }
        fact.setDurationMs((int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start));
        saveLog(def, fact, agent, conversationId, cur);
        return fact;
    }

    private void saveLog(ToolDef def, ToolCallFact fact, Agent agent, Long conversationId, LoginUser cur) {
        try {
            ToolCallLog l = new ToolCallLog();
            l.setToolId(def.getId());
            l.setToolCode(def.getCode());
            l.setToolName(def.getName());
            l.setAgentId(agent == null ? null : agent.getId());
            l.setConversationId(conversationId);
            l.setTriggerSource(fact.getTriggerSource());
            l.setUserId(cur.getUserId());
            l.setArgsJson(om.writeValueAsString(fact.getArgs() == null ? Map.of() : fact.getArgs()));
            l.setResultText(fact.getResult());
            l.setStatus(fact.getStatus());
            l.setErrorMsg(fact.getErrorMsg());
            l.setDurationMs(fact.getDurationMs());
            logMapper.insert(l);
        } catch (Exception e) {
            log.warn("save tool call log failed: {}", e.toString());
        }
    }

    // ---------- 内置工具 ----------

    private String executeBuiltin(ToolDef def, Map<String, Object> args, Agent agent) {
        if (CODE_KB_SEARCH.equals(def.getCode())) {
            return builtinKbSearch(args, agent);
        }
        if (CODE_ONT_SEARCH.equals(def.getCode())) {
            return builtinOntSearch(args, agent);
        }
        throw new BizException("未知的内置工具：" + def.getCode());
    }

    private String builtinKbSearch(Map<String, Object> args, Agent agent) {
        String query = strArg(args, "query");
        if (!StringUtils.hasText(query)) {
            throw new BizException("缺少必填参数 query");
        }
        int topK = intArg(args, "topK", 4, 1, 8);
        List<Long> kbIds = new ArrayList<>();
        if (agent != null && StringUtils.hasText(agent.getKbIds())) {
            kbIds = parseIds(agent.getKbIds());
        }
        if (kbIds.isEmpty()) {
            for (KbBase b : kbService.listBases()) {
                if (Integer.valueOf(1).equals(b.getStatus())) {
                    kbIds.add(b.getId());
                }
            }
        }
        List<SearchHitVO> hits = new ArrayList<>();
        for (Long kbId : kbIds) {
            try {
                SearchReq sr = new SearchReq();
                sr.setKbId(kbId);
                sr.setQuery(query);
                sr.setTopK(topK);
                List<SearchHitVO> part = kbService.search(sr);
                if (part != null) {
                    hits.addAll(part);
                }
            } catch (BizException e) {
                // 不可见 / 已删除的库跳过
            }
        }
        hits.sort((a, b) -> Double.compare(b.getScore() == null ? 0 : b.getScore(),
                a.getScore() == null ? 0 : a.getScore()));
        if (hits.size() > topK) {
            hits = new ArrayList<>(hits.subList(0, topK));
        }
        if (hits.isEmpty()) {
            return "未检索到与「" + query + "」相关的知识库片段。";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("知识库检索结果（关键词：").append(query).append("）：\n");
        for (int i = 0; i < hits.size(); i++) {
            SearchHitVO h = hits.get(i);
            sb.append('[').append(i + 1).append("] 《")
                    .append(h.getDocName() == null ? "未知文档" : h.getDocName()).append('》');
            if (StringUtils.hasText(h.getSection())) {
                sb.append(" · ").append(h.getSection());
            }
            sb.append("（第 ").append(h.getSeq() == null ? "?" : h.getSeq()).append(" 片");
            if ("TABLE".equals(h.getChunkType())) {
                sb.append("，表格");
            }
            sb.append("）\n").append(h.getContent() == null ? "" : h.getContent()).append("\n\n");
        }
        return sb.toString().trim();
    }

    private String builtinOntSearch(Map<String, Object> args, Agent agent) {
        String keyword = strArg(args, "keyword");
        if (!StringUtils.hasText(keyword)) {
            throw new BizException("缺少必填参数 keyword");
        }
        // 智能体绑定多个本体域时全部检索；未绑定智能体（页面测试）时取参数 domainId / domainIds
        List<Long> domainIds = parseAgentDomainIds(agent);
        if (domainIds.isEmpty()) {
            Long argId = longArg(args, "domainId");
            if (argId != null) {
                domainIds.add(argId);
            } else {
                domainIds.addAll(parseDomainIdArg(args.get("domainIds")));
            }
        }
        if (domainIds.isEmpty()) {
            throw new BizException("未指定本体域：请为智能体绑定本体域，或在参数中传入 domainId / domainIds");
        }
        List<Domain> domains = new ArrayList<>();
        for (Long id : domainIds) {
            Domain d = domainMapper.get(id);
            if (d != null && domains.stream().noneMatch(x -> Objects.equals(x.getId(), d.getId()))) {
                domains.add(d);
            }
        }
        if (domains.isEmpty()) {
            throw new BizException("本体域不存在（id=" + domainIds.get(0) + "）");
        }
        int limit = intArg(args, "limit", 8, 1, 20);
        String scope = domains.stream().map(Domain::getName).collect(Collectors.joining("、"));
        if (domains.size() == 1) {
            String body = searchOntDomain(domains.get(0), keyword, limit);
            if (body == null) {
                return "未在本体域「" + scope + "」中找到与「" + keyword + "」匹配的实体或关系。";
            }
            return "本体域「" + scope + "」检索结果（关键词：" + keyword + "）：\n" + body;
        }
        // 多域：同样按域分配预算（每域至少 1 条），合并为分段结果
        StringBuilder sb = new StringBuilder();
        List<String> matched = new ArrayList<>();
        List<String> blocks = new ArrayList<>();
        int n = domains.size();
        int used = 0;
        for (int i = 0; i < n; i++) {
            int remaining = limit - used;
            if (remaining <= 0) {
                break;
            }
            int budget = Math.max(1, remaining / (n - i));
            Domain d = domains.get(i);
            String body = searchOntDomain(d, keyword, Math.min(budget, remaining));
            if (body == null) {
                continue;
            }
            matched.add(d.getName());
            blocks.add("【" + d.getName() + "】\n" + body);
            // 估算已用条数（以实体行数计，与单域预算口径一致）
            used += countEntityLines(body);
        }
        if (blocks.isEmpty()) {
            return "未在本体域「" + scope + "」中找到与「" + keyword + "」匹配的实体或关系。";
        }
        sb.append("本体域「").append(String.join("、", matched)).append("」检索结果（关键词：")
                .append(keyword).append("）：\n");
        sb.append(String.join("\n", blocks));
        return sb.toString().trim();
    }

    private int countEntityLines(String body) {
        int count = 0;
        boolean inEntity = false;
        for (String line : body.split("\n")) {
            if (line.startsWith("实体：")) {
                inEntity = true;
                continue;
            }
            if (line.startsWith("关系：")) {
                inEntity = false;
                continue;
            }
            if (inEntity && line.startsWith("- ")) {
                count++;
            }
        }
        return Math.max(1, count);
    }

    /** 单个本体域内按关键词检索实体并扩展一跳关系；无命中返回 null，否则返回「实体：… / 关系：…」正文 */
    private String searchOntDomain(Domain domain, String keyword, int limit) {
        Long domainId = domain.getId();
        String kw = keyword.toLowerCase(Locale.ROOT);

        List<ObjectType> types = ontologyService.listObjectTypes(domainId, null);
        Map<Long, String> typeNames = new HashMap<>();
        Set<Long> matchedTypes = new HashSet<>();
        for (ObjectType t : types) {
            typeNames.put(t.getId(), t.getName());
            if (t.getName() != null && t.getName().toLowerCase(Locale.ROOT).contains(kw)) {
                matchedTypes.add(t.getId());
            }
        }
        List<OntInstance> instances = ontologyService.listInstances(domainId, null);
        Map<Long, OntInstance> instMap = new LinkedHashMap<>();
        Map<Long, Map<String, Object>> propsMap = new HashMap<>();
        Map<Long, Double> scores = new HashMap<>();
        for (OntInstance in : instances) {
            instMap.put(in.getId(), in);
            Map<String, Object> props = parseProps(in.getPropsJson());
            propsMap.put(in.getId(), props);
            double s = 0;
            String name = in.getName() == null ? "" : in.getName();
            String nl = name.toLowerCase(Locale.ROOT);
            if (nl.equals(kw)) {
                s += 20;
            } else if (nl.contains(kw)) {
                s += 12;
            }
            for (Object v : props.values()) {
                if (v != null && String.valueOf(v).toLowerCase(Locale.ROOT).contains(kw)) {
                    s += 5;
                    break;
                }
            }
            if (matchedTypes.contains(in.getObjectTypeId())) {
                s += 1;
            }
            if (s > 0) {
                scores.put(in.getId(), s);
            }
        }
        List<Long> ordered = new ArrayList<>();
        scores.entrySet().stream()
                .sorted((a, b) -> {
                    int c = Double.compare(b.getValue(), a.getValue());
                    return c != 0 ? c : Long.compare(a.getKey(), b.getKey());
                })
                .forEach(e -> ordered.add(e.getKey()));
        List<Long> picked = new ArrayList<>();
        for (Long id : ordered) {
            if (picked.size() >= limit) {
                break;
            }
            picked.add(id);
        }

        List<OntEdge> edges = ontologyService.listEdges(domainId);
        Map<Long, List<Long>> adj = new HashMap<>();
        for (OntEdge e : edges) {
            if (!instMap.containsKey(e.getSrcInstanceId()) || !instMap.containsKey(e.getDstInstanceId())) {
                continue;
            }
            adj.computeIfAbsent(e.getSrcInstanceId(), k -> new ArrayList<>()).add(e.getDstInstanceId());
            adj.computeIfAbsent(e.getDstInstanceId(), k -> new ArrayList<>()).add(e.getSrcInstanceId());
        }
        // 命中不足时沿关系边扩展一跳相邻实体
        if (!picked.isEmpty() && picked.size() < limit) {
            LinkedHashSet<Long> expanded = new LinkedHashSet<>(picked);
            List<Long> frontier = new ArrayList<>(picked);
            while (expanded.size() < limit && !frontier.isEmpty()) {
                List<Long> next = new ArrayList<>();
                for (Long id : frontier) {
                    for (Long nb : adj.getOrDefault(id, List.of())) {
                        if (expanded.size() >= limit) {
                            break;
                        }
                        if (expanded.add(nb)) {
                            next.add(nb);
                        }
                    }
                }
                frontier = next;
            }
            picked = new ArrayList<>(expanded);
        }
        if (picked.isEmpty()) {
            return null;
        }
        Set<Long> pickedSet = new LinkedHashSet<>(picked);
        Map<Long, String> relNames = new HashMap<>();
        for (RelationType rt : ontologyService.listRelationTypes(domainId, null)) {
            relNames.put(rt.getId(), rt.getName());
        }
        StringBuilder sb = new StringBuilder();
        sb.append("实体：\n");
        for (Long id : picked) {
            OntInstance in = instMap.get(id);
            if (in == null) {
                continue;
            }
            sb.append("- [").append(typeNames.getOrDefault(in.getObjectTypeId(), "未知类型")).append("] ")
                    .append(in.getName());
            Map<String, Object> props = propsMap.getOrDefault(id, Map.of());
            if (!props.isEmpty()) {
                sb.append("（");
                boolean first = true;
                for (Map.Entry<String, Object> en : props.entrySet()) {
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
        List<String> relLines = new ArrayList<>();
        for (OntEdge e : edges) {
            if (pickedSet.contains(e.getSrcInstanceId()) && pickedSet.contains(e.getDstInstanceId())) {
                OntInstance s = instMap.get(e.getSrcInstanceId());
                OntInstance d = instMap.get(e.getDstInstanceId());
                if (s == null || d == null) {
                    continue;
                }
                relLines.add("- [" + typeNames.getOrDefault(s.getObjectTypeId(), "") + "] " + s.getName()
                        + " --[" + relNames.getOrDefault(e.getRelationTypeId(), "关系") + "]--> ["
                        + typeNames.getOrDefault(d.getObjectTypeId(), "") + "] " + d.getName());
            }
        }
        if (!relLines.isEmpty()) {
            sb.append("关系：\n");
            for (String line : relLines) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString().trim();
    }

    private List<Long> parseAgentDomainIds(Agent agent) {
        List<Long> ids = new ArrayList<>();
        if (agent == null) {
            return ids;
        }
        ids.addAll(parseIds(agent.getDomainIds()));
        if (ids.isEmpty() && agent.getDomainId() != null) {
            ids.add(agent.getDomainId());
        }
        return ids;
    }

    private List<Long> parseDomainIdArg(Object raw) {
        List<Long> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        if (raw instanceof Collection<?> c) {
            for (Object o : c) {
                if (o == null) {
                    continue;
                }
                try {
                    out.add(Long.parseLong(String.valueOf(o).trim()));
                } catch (Exception ignore) {
                    // 非法 id 忽略
                }
            }
            return out;
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty()) {
            return out;
        }
        if (s.startsWith("[")) {
            out.addAll(parseIds(s));
            return out;
        }
        for (String p : s.split("[,，\\s]+")) {
            try {
                if (!p.isBlank()) {
                    out.add(Long.parseLong(p));
                }
            } catch (Exception ignore) {
                // 非法 id 忽略
            }
        }
        return out;
    }

    // ---------- HTTP 工具 ----------

    private String executeHttp(ToolDef def, Map<String, Object> args) {
        HttpConfig cfg = parseConfig(def.getConfigJson());
        if (cfg == null || !StringUtils.hasText(cfg.url)) {
            throw new BizException("HTTP 工具未配置请求地址");
        }
        String method = cfg.method == null ? "GET" : cfg.method.toUpperCase(Locale.ROOT);
        if (!METHODS.contains(method)) {
            throw new BizException("不支持的请求方法：" + method);
        }
        Map<String, Object> used = new LinkedHashMap<>();
        String url = replacePlaceholders(cfg.url, args, used, true);
        Map<String, String> headers = new LinkedHashMap<>();
        if (cfg.headers != null) {
            for (ToolHeader h : cfg.headers) {
                if (h == null || !StringUtils.hasText(h.getName())) {
                    continue;
                }
                String plain = decryptHeaderValue(h.getName().trim(), h.getValue());
                headers.put(h.getName().trim(), replacePlaceholders(plain, args, used, false));
            }
        }
        Map<String, Object> remain = new LinkedHashMap<>();
        for (ToolParam p : parseParams(def.getParamsJson())) {
            if (p == null || !StringUtils.hasText(p.getName()) || used.containsKey(p.getName())) {
                continue;
            }
            if (args.containsKey(p.getName()) && args.get(p.getName()) != null) {
                remain.put(p.getName(), args.get(p.getName()));
            }
        }
        String body = null;
        if ("GET".equals(method) || "DELETE".equals(method)) {
            if (!remain.isEmpty()) {
                StringBuilder sb = new StringBuilder(url);
                boolean hasQuery = url.contains("?");
                for (Map.Entry<String, Object> en : remain.entrySet()) {
                    sb.append(hasQuery ? '&' : '?');
                    hasQuery = true;
                    sb.append(enc(en.getKey())).append('=').append(enc(String.valueOf(en.getValue())));
                }
                url = sb.toString();
            }
        } else if (!remain.isEmpty()) {
            try {
                body = om.writeValueAsString(remain);
            } catch (Exception e) {
                throw new BizException("序列化请求体失败");
            }
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (Exception e) {
            throw new BizException("请求地址不合法：" + url);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new BizException("仅支持 http / https 协议");
        }
        httpGuard.checkBeforeRequest(uri);
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT);
            if (body != null && !headers.containsKey("Content-Type")) {
                headers.put("Content-Type", "application/json");
            }
            headers.forEach(rb::header);
            if (body == null) {
                rb.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                rb.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            }
            HttpResponse<InputStream> resp = http.send(rb.build(), HttpResponse.BodyHandlers.ofInputStream());
            String text;
            try (InputStream in = resp.body()) {
                byte[] buf = in.readNBytes(MAX_RESPONSE_BYTES);
                text = new String(buf, StandardCharsets.UTF_8);
            }
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                throw new BizException("HTTP " + resp.statusCode() + "：" + limit(text.replaceAll("\\s+", " ").trim(), 200));
            }
            if (!StringUtils.hasText(text)) {
                return "接口返回空内容（HTTP " + resp.statusCode() + "）";
            }
            if (text.length() > MAX_RESULT_CHARS) {
                text = text.substring(0, MAX_RESULT_CHARS) + "…（内容过长已截断）";
            }
            return text;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new BizException("接口调用超时（" + REQUEST_TIMEOUT.toSeconds() + "s）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("接口调用被中断");
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("接口调用失败：" + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " " + e.getMessage()));
        }
    }

    // ---------- MCP 工具 ----------

    /** 调用 MCP 服务端 tools/call；结果文本由 doExecute 统一截断并写入调用日志 */
    private String executeMcp(ToolDef def, Map<String, Object> args) {
        if (def.getServerId() == null) {
            throw new BizException("MCP 工具未关联 MCP 服务");
        }
        McpServer server = mcpServerMapper.get(def.getServerId());
        if (server == null) {
            throw new BizException("所属 MCP 服务不存在（可能已删除）");
        }
        if (!Integer.valueOf(1).equals(server.getStatus())) {
            throw new BizException("MCP 服务「" + server.getName() + "」已停用");
        }
        McpConfig cfg = parseMcpConfig(def.getConfigJson());
        String remoteName = cfg != null && StringUtils.hasText(cfg.remoteName) ? cfg.remoteName : def.getRemoteName();
        if (!StringUtils.hasText(remoteName)) {
            throw new BizException("MCP 工具未记录远程工具名，请在工具页重新同步该 MCP 服务");
        }
        URI uri = mcpServerService.requireEndpoint(server.getEndpoint());
        Map<String, String> headers = mcpServerService.authHeaders(server);
        McpClient.Session session = mcpClient.open(uri, headers);
        McpClient.CallResult res = session.callTool(remoteName, coerceMcpArgs(def, args));
        if (res.isError) {
            throw new BizException("MCP 工具返回错误：" + (StringUtils.hasText(res.text) ? limit(res.text, 400) : "（无详情）"));
        }
        return res.text;
    }

    /** 调用目标智能体对话：question 参数作为提问，answer 作为工具结果；防 A→B→A 递归 */
    private String executeAgent(ToolDef def, Map<String, Object> args) {
        Long agentId = parseAgentId(def.getConfigJson());
        if (agentId == null) {
            throw new BizException("智能体工具未绑定目标智能体");
        }
        Agent target = agentMapper.get(agentId);
        if (target == null) {
            throw new BizException("目标智能体不存在（可能已删除）");
        }
        if (!Integer.valueOf(1).equals(target.getStatus())) {
            throw new BizException("目标智能体「" + target.getName() + "」已停用");
        }
        Deque<Long> stack = AGENT_STACK.get();
        if (stack.contains(agentId)) {
            throw new BizException("检测到智能体递归调用（" + target.getName() + " 已在调用链中），已拒绝");
        }
        if (stack.size() >= MAX_AGENT_TOOL_DEPTH) {
            throw new BizException("智能体工具嵌套超过 " + MAX_AGENT_TOOL_DEPTH + " 层，已拒绝");
        }
        String question = strArg(args, "question");
        if (!StringUtils.hasText(question)) {
            throw new BizException("缺少必填参数 question");
        }
        ChatReq chatReq = new ChatReq();
        chatReq.setAgentId(agentId);
        chatReq.setQuestion(question);
        stack.push(agentId);
        try {
            ChatVO vo = agentChatService.chat(chatReq);
            if (vo == null || !StringUtils.hasText(vo.getAnswer())) {
                return "（智能体「" + target.getName() + "」未返回内容）";
            }
            return vo.getAnswer();
        } finally {
            stack.pop();
        }
    }

    public McpConfig parseMcpConfig(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return om.readValue(json, McpConfig.class);
        } catch (Exception e) {
            return null;
        }
    }

    /** MCP 工具的原始 JSON Schema（用于给模型的 function parameters）；无则返回 null，回退按参数列表生成 */
    public Map<String, Object> mcpInputSchema(ToolDef def) {
        McpConfig cfg = parseMcpConfig(def == null ? null : def.getConfigJson());
        if (cfg == null || cfg.inputSchema == null || cfg.inputSchema.isEmpty()) {
            return null;
        }
        return cfg.inputSchema;
    }

    /** 按 MCP 原始 schema 对字符串入参做类型纠正（页面测试 / 工作流模板里数字、布尔、JSON 串） */
    @SuppressWarnings("unchecked")
    private Map<String, Object> coerceMcpArgs(ToolDef def, Map<String, Object> args) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (args != null) {
            out.putAll(args);
        }
        Map<String, Object> schema = mcpInputSchema(def);
        Object propsRaw = schema == null ? null : schema.get("properties");
        if (!(propsRaw instanceof Map<?, ?>)) {
            return out;
        }
        Map<String, Object> props = (Map<String, Object>) propsRaw;
        for (Map.Entry<String, Object> en : new ArrayList<>(out.entrySet())) {
            if (!(en.getValue() instanceof String str)) {
                continue;
            }
            String type = schemaPropType(props.get(en.getKey()));
            String t = str.trim();
            try {
                if ("integer".equals(type)) {
                    out.put(en.getKey(), Long.parseLong(t));
                } else if ("number".equals(type)) {
                    out.put(en.getKey(), Double.parseDouble(t));
                } else if ("boolean".equals(type) && ("true".equalsIgnoreCase(t) || "false".equalsIgnoreCase(t))) {
                    out.put(en.getKey(), Boolean.parseBoolean(t));
                } else if (("array".equals(type) || "object".equals(type))
                        && ((t.startsWith("[") && t.endsWith("]")) || (t.startsWith("{") && t.endsWith("}")))) {
                    out.put(en.getKey(), om.readValue(t, Object.class));
                }
            } catch (Exception ignore) {
                // 转换失败保留原值，由 MCP 服务端校验并返回错误
            }
        }
        return out;
    }

    private String schemaPropType(Object prop) {
        if (!(prop instanceof Map<?, ?> m)) {
            return "";
        }
        Object ty = m.get("type");
        if (ty instanceof String s) {
            return s;
        }
        if (ty instanceof Collection<?> c) {
            for (Object o : c) {
                if (o instanceof String s && !"null".equals(s)) {
                    return s;
                }
            }
        }
        return "";
    }

    private String replacePlaceholders(String tpl, Map<String, Object> args, Map<String, Object> used, boolean encode) {
        if (tpl == null || !tpl.contains("{{")) {
            return tpl == null ? "" : tpl;
        }
        String out = tpl;
        for (Map.Entry<String, Object> en : args.entrySet()) {
            String token = "{{" + en.getKey() + "}}";
            if (!out.contains(token)) {
                continue;
            }
            String val = en.getValue() == null ? "" : String.valueOf(en.getValue());
            out = out.replace(token, encode ? enc(val) : val);
            used.put(en.getKey(), en.getValue());
        }
        return out;
    }

    private String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    // ---------- 请求头加解密 ----------

    private String encryptHeaderValue(String plain) {
        if (plain == null || plain.isEmpty()) {
            return "";
        }
        try {
            return ENC_PREFIX + dsCrypto.encrypt(plain);
        } catch (Exception e) {
            throw new BizException("请求头值加密失败，请检查加密密钥配置");
        }
    }

    /** 解密请求头值；无前缀视为历史明文（兼容旧配置） */
    private String decryptHeaderValue(String headerName, String stored) {
        if (stored == null || stored.isEmpty()) {
            return "";
        }
        if (!stored.startsWith(ENC_PREFIX)) {
            return stored;
        }
        try {
            return dsCrypto.decrypt(stored.substring(ENC_PREFIX.length()));
        } catch (Exception e) {
            log.warn("tool header decrypt failed: {}", headerName);
            throw new BizException("请求头「" + headerName + "」解密失败，请检查加密密钥或重新填写该请求头");
        }
    }

    // ==================== 校验与转换 ====================

    private void applyBuiltinEditable(ToolDef t, ToolReq req) {
        String name = req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty()) {
            throw new BizException("请填写工具名称");
        }
        if (name.length() > 64) {
            throw new BizException("工具名称不能超过 64 字");
        }
        String desc = req.getDescription() == null ? "" : req.getDescription().trim();
        if (desc.isEmpty()) {
            throw new BizException("请填写工具说明（模型据此判断何时调用）");
        }
        if (desc.length() > 500) {
            throw new BizException("工具说明不能超过 500 字");
        }
        int status = req.getStatus() == null ? 1 : req.getStatus();
        if (status != 0 && status != 1) {
            throw new BizException("状态只能是 1（启用）或 0（停用）");
        }
        t.setName(name);
        t.setDescription(desc);
        t.setStatus(status);
    }

    /** AGENT 工具配置：code/name/desc/params/status + 目标智能体（存 configJson={agentId}） */
    private void applyAgent(ToolDef t, ToolReq req) {
        applyAgent(t, req, null);
    }

    private void applyAgent(ToolDef t, ToolReq req, ToolDef old) {
        String code = req.getCode() == null ? "" : req.getCode().trim();
        if (!code.matches(CODE_REGEX)) {
            throw new BizException("工具编码需以字母开头，仅含字母、数字、下划线，长度 2~40（模型函数名）");
        }
        String name = req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty() || name.length() > 64) {
            throw new BizException("请填写工具名称（不超过 64 字）");
        }
        String desc = req.getDescription() == null ? "" : req.getDescription().trim();
        if (desc.isEmpty() || desc.length() > 500) {
            throw new BizException("请填写工具说明（不超过 500 字，模型据此判断何时调用）");
        }
        Long agentId = req.getAgentId() != null ? req.getAgentId() : (old == null ? null : parseAgentId(old.getConfigJson()));
        if (agentId == null || agentMapper.get(agentId) == null) {
            throw new BizException("请选择要作为工具调用的智能体");
        }
        int status = req.getStatus() == null ? (old != null ? old.getStatus() : 1) : req.getStatus();
        if (status != 0 && status != 1) {
            throw new BizException("状态只能是 1（启用）或 0（停用）");
        }
        List<ToolParam> params = new ArrayList<>();
        if (req.getParams() != null) {
            if (req.getParams().size() > MAX_PARAMS) {
                throw new BizException("参数不能超过 " + MAX_PARAMS + " 个");
            }
            Set<String> seen = new HashSet<>();
            for (ToolParam p : req.getParams()) {
                if (p == null || !StringUtils.hasText(p.getName())) {
                    continue;
                }
                String pn = p.getName().trim();
                if (!pn.matches(PARAM_REGEX) || !seen.add(pn)) {
                    throw new BizException("参数名不合法或重复：" + pn);
                }
                String pt = p.getType() == null ? "string" : p.getType().trim().toLowerCase(Locale.ROOT);
                if (!PARAM_TYPES.contains(pt)) {
                    throw new BizException("参数「" + pn + "」类型仅支持 string / integer / number / boolean");
                }
                ToolParam np = new ToolParam();
                np.setName(pn);
                np.setType(pt);
                np.setDescription(p.getDescription() == null ? "" : p.getDescription().trim());
                np.setRequired(Boolean.TRUE.equals(p.getRequired()));
                params.add(np);
            }
        }
        // 智能体工具至少要有 question 参数（作为提问内容），缺省自动补一个
        boolean hasQuestion = params.stream().anyMatch(p -> "question".equals(p.getName()));
        if (!hasQuestion) {
            ToolParam q = new ToolParam();
            q.setName("question");
            q.setType("string");
            q.setDescription("向该智能体提出的问题");
            q.setRequired(true);
            params.add(0, q);
        }
        t.setCode(code);
        t.setName(name);
        t.setDescription(desc);
        t.setStatus(status);
        t.setConfigJson(writeJson(Map.of("agentId", agentId)));
        t.setParamsJson(writeJson(params));
    }

    private Long parseAgentId(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            Map<String, Object> m = om.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
            return m == null ? null : parseLongArg(m.get("agentId"));
        } catch (Exception e) {
            return null;
        }
    }

    private Long parseLongArg(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (Exception e) {
            return null;
        }
    }

    private void applyHttp(ToolDef t, ToolReq req, ToolDef old) {
        // 旧请求头（name 小写 → 已存值，可能为密文或历史明文），用于「编辑时留空保持原值」
        Map<String, String> oldHeaderValues = new HashMap<>();
        if (old != null) {
            HttpConfig oc = parseConfig(old.getConfigJson());
            if (oc != null && oc.headers != null) {
                for (ToolHeader oh : oc.headers) {
                    if (oh != null && StringUtils.hasText(oh.getName())) {
                        oldHeaderValues.put(oh.getName().trim().toLowerCase(Locale.ROOT),
                                oh.getValue() == null ? "" : oh.getValue());
                    }
                }
            }
        }
        String code = req.getCode() == null ? "" : req.getCode().trim();
        if (!code.matches(CODE_REGEX)) {
            throw new BizException("工具编码需以字母开头，仅含字母、数字、下划线，长度 2~40（模型函数名）");
        }
        String name = req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty()) {
            throw new BizException("请填写工具名称");
        }
        if (name.length() > 64) {
            throw new BizException("工具名称不能超过 64 字");
        }
        String desc = req.getDescription() == null ? "" : req.getDescription().trim();
        if (desc.isEmpty()) {
            throw new BizException("请填写工具说明（模型据此判断何时调用）");
        }
        if (desc.length() > 500) {
            throw new BizException("工具说明不能超过 500 字");
        }
        String url = req.getUrl() == null ? "" : req.getUrl().trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new BizException("请求地址需以 http:// 或 https:// 开头");
        }
        String afterScheme = url.substring(url.indexOf("://") + 3);
        int cut = afterScheme.length();
        for (char c : new char[]{'/', '?', '#'}) {
            int idx = afterScheme.indexOf(c);
            if (idx >= 0) {
                cut = Math.min(cut, idx);
            }
        }
        String rawAuthority = afterScheme.substring(0, cut);
        if (rawAuthority.contains("{") || rawAuthority.contains("}")) {
            throw new BizException("请求地址的主机名不能包含 {{参数}} 占位符");
        }
        try {
            URI uri = URI.create(url.replace("{{", "%7B%7B").replace("}}", "%7D%7D"));
            if (!StringUtils.hasText(uri.getHost())) {
                throw new BizException("请求地址缺少主机名");
            }
            httpGuard.validateConfigUrl(uri);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("请求地址不合法");
        }
        String method = req.getMethod() == null ? "GET" : req.getMethod().trim().toUpperCase(Locale.ROOT);
        if (!METHODS.contains(method)) {
            throw new BizException("请求方法仅支持 GET / POST / PUT / PATCH / DELETE");
        }
        List<ToolHeader> headers = new ArrayList<>();
        if (req.getHeaders() != null) {
            if (req.getHeaders().size() > MAX_HEADERS) {
                throw new BizException("请求头不能超过 " + MAX_HEADERS + " 个");
            }
            for (ToolHeader h : req.getHeaders()) {
                if (h == null || (!StringUtils.hasText(h.getName()) && !StringUtils.hasText(h.getValue()))) {
                    continue;
                }
                String hn = h.getName() == null ? "" : h.getName().trim();
                String hv = h.getValue() == null ? "" : h.getValue();
                if (!hn.matches("^[A-Za-z0-9!#$%&'*+.^_`|~-]{1,64}$")) {
                    throw new BizException("请求头名称不合法：" + hn);
                }
                if (hv.contains("\r") || hv.contains("\n")) {
                    throw new BizException("请求头「" + hn + "」的值不能包含换行");
                }
                if (hv.length() > 2000) {
                    throw new BizException("请求头「" + hn + "」的值过长");
                }
                // 值一律加密存储；留空且同名旧请求头已有值时沿用旧值（兼容历史明文并就地加密）
                String stored;
                if (!hv.isEmpty()) {
                    stored = encryptHeaderValue(hv);
                } else {
                    String oldVal = oldHeaderValues.get(hn.toLowerCase(Locale.ROOT));
                    if (StringUtils.hasText(oldVal)) {
                        stored = oldVal.startsWith(ENC_PREFIX) ? oldVal : encryptHeaderValue(oldVal);
                    } else {
                        stored = "";
                    }
                }
                ToolHeader nh = new ToolHeader();
                nh.setName(hn);
                nh.setValue(stored);
                headers.add(nh);
            }
        }
        List<ToolParam> params = new ArrayList<>();
        if (req.getParams() != null) {
            if (req.getParams().size() > MAX_PARAMS) {
                throw new BizException("参数不能超过 " + MAX_PARAMS + " 个");
            }
            Set<String> seen = new HashSet<>();
            for (ToolParam p : req.getParams()) {
                if (p == null || !StringUtils.hasText(p.getName())) {
                    continue;
                }
                String pn = p.getName().trim();
                if (!pn.matches(PARAM_REGEX)) {
                    throw new BizException("参数名不合法：" + pn + "（字母或下划线开头，仅字母数字下划线）");
                }
                if (!seen.add(pn)) {
                    throw new BizException("参数名重复：" + pn);
                }
                String pt = p.getType() == null ? "string" : p.getType().trim().toLowerCase(Locale.ROOT);
                if (!PARAM_TYPES.contains(pt)) {
                    throw new BizException("参数「" + pn + "」类型仅支持 string / integer / number / boolean");
                }
                String pd = p.getDescription() == null ? "" : p.getDescription().trim();
                if (pd.length() > 200) {
                    throw new BizException("参数「" + pn + "」说明不能超过 200 字");
                }
                ToolParam np = new ToolParam();
                np.setName(pn);
                np.setType(pt);
                np.setDescription(pd);
                np.setRequired(Boolean.TRUE.equals(p.getRequired()));
                params.add(np);
            }
        }
        int status = req.getStatus() == null ? (old != null ? 1 : 1) : req.getStatus();
        if (status != 0 && status != 1) {
            throw new BizException("状态只能是 1（启用）或 0（停用）");
        }
        HttpConfig cfg = new HttpConfig();
        cfg.url = url;
        cfg.method = method;
        cfg.headers = headers;
        t.setCode(code);
        t.setName(name);
        t.setDescription(desc);
        t.setStatus(status);
        t.setConfigJson(writeJson(cfg));
        t.setParamsJson(writeJson(params));
    }

    public ToolVO toVO(ToolDef t) {
        ToolVO vo = new ToolVO();
        vo.setId(t.getId());
        vo.setOrgId(t.getOrgId());
        if (t.getOrgId() != null && t.getOrgId() != 0) {
            SysOrg org = orgMapper.get(t.getOrgId());
            if (org != null) {
                vo.setOrgName(org.getName());
            }
        } else {
            vo.setOrgName("全局");
        }
        vo.setCode(t.getCode());
        vo.setName(t.getName());
        vo.setDescription(t.getDescription());
        vo.setType(t.getType());
        vo.setBuiltin(TYPE_BUILTIN.equals(t.getType()));
        if (TYPE_MCP.equals(t.getType())) {
            vo.setServerId(t.getServerId());
            vo.setRemoteName(t.getRemoteName());
            if (t.getServerId() != null) {
                McpServer s = mcpServerMapper.get(t.getServerId());
                if (s != null) {
                    vo.setServerName(s.getName());
                }
            }
        }
        if (TYPE_AGENT.equals(t.getType())) {
            Long aid = parseAgentId(t.getConfigJson());
            vo.setAgentId(aid);
            if (aid != null) {
                Agent a = agentMapper.get(aid);
                if (a != null) {
                    vo.setAgentName(a.getName());
                }
            }
        }
        if (TYPE_HTTP.equals(t.getType())) {
            HttpConfig cfg = parseConfig(t.getConfigJson());
            if (cfg != null) {
                vo.setUrl(cfg.url);
                vo.setMethod(cfg.method);
                List<ToolHeader> safeHeaders = new ArrayList<>();
                if (cfg.headers != null) {
                    for (ToolHeader h : cfg.headers) {
                        if (h == null) {
                            continue;
                        }
                        ToolHeader vh = new ToolHeader();
                        vh.setName(h.getName());
                        boolean has = h.getValue() != null && !h.getValue().isEmpty();
                        // 密文 / 历史明文都不出后端，只回显是否已有值与掩码
                        vh.setValue("");
                        vh.setHasValue(has);
                        vh.setMaskedValue(has ? MASKED_VALUE : "");
                        safeHeaders.add(vh);
                    }
                }
                vo.setHeaders(safeHeaders);
            }
        }
        vo.setParams(parseParams(t.getParamsJson()));
        vo.setStatus(t.getStatus());
        vo.setCreatedAt(t.getCreatedAt());
        vo.setUpdatedAt(t.getUpdatedAt());
        return vo;
    }

    public HttpConfig parseConfig(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return om.readValue(json, HttpConfig.class);
        } catch (Exception e) {
            return null;
        }
    }

    public List<ToolParam> parseParams(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            List<ToolParam> list = om.readValue(json, new TypeReference<List<ToolParam>>() {});
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    public List<Long> parseIds(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            List<Long> ids = om.readValue(json, new TypeReference<List<Long>>() {});
            List<Long> out = new ArrayList<>();
            if (ids != null) {
                for (Long id : ids) {
                    if (id != null && !out.contains(id)) {
                        out.add(id);
                    }
                }
            }
            return out;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private String writeJson(Object o) {
        try {
            return om.writeValueAsString(o);
        } catch (Exception e) {
            throw new BizException("工具配置序列化失败");
        }
    }

    private Map<String, Object> parseProps(String json) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            Map<String, Object> m = om.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
            return m == null ? Map.of() : m;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String strArg(Map<String, Object> args, String key) {
        Object v = args.get(key);
        return v == null ? null : String.valueOf(v).trim();
    }

    private Long longArg(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) {
            return null;
        }
        try {
            if (v instanceof Number n) {
                return n.longValue();
            }
            String s = String.valueOf(v).trim();
            return s.isEmpty() ? null : Long.parseLong(s);
        } catch (Exception e) {
            throw new BizException("参数 " + key + " 需为整数");
        }
    }

    private int intArg(Map<String, Object> args, String key, int def, int min, int max) {
        Object v = args.get(key);
        if (v == null) {
            return def;
        }
        try {
            int n = v instanceof Number num ? num.intValue() : Integer.parseInt(String.valueOf(v).trim());
            return Math.max(min, Math.min(max, n));
        } catch (Exception e) {
            return def;
        }
    }

    private String limit(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    private boolean canSee(ToolDef t, LoginUser cur, Set<Long> visible) {
        if (t.getOrgId() != null && t.getOrgId() == 0) {
            return true;
        }
        return visible == null || visible.contains(t.getOrgId()) || Objects.equals(cur.getUserId(), t.getCreatedBy());
    }

    /** null 表示不限（ADMIN 或 ALL）；否则为可见组织 id 集合，SELF 返回空集（只看自己创建的） */
    private Set<Long> visibleOrgIds(LoginUser cur) {
        if (cur.isAdmin() || "ALL".equals(cur.getDataScope())) {
            return null;
        }
        if (cur.getOrgId() == null || "SELF".equals(cur.getDataScope())) {
            return Set.of();
        }
        if ("ORG_AND_CHILD".equals(cur.getDataScope())) {
            return orgService.subtreeIds(cur.getOrgId());
        }
        return Set.of(cur.getOrgId());
    }
}
