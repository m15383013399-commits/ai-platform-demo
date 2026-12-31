package com.aiplatform.agent.service;

import com.aiplatform.agent.dto.*;
import com.aiplatform.agent.entity.Agent;
import com.aiplatform.agent.entity.AgentConversation;
import com.aiplatform.agent.entity.AgentMessage;
import com.aiplatform.agent.mapper.AgentConversationMapper;
import com.aiplatform.agent.mapper.AgentMapper;
import com.aiplatform.agent.mapper.AgentMessageMapper;
import com.aiplatform.ai.entity.AiModel;
import com.aiplatform.ai.mapper.AiModelMapper;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.dto.SearchHitVO;
import com.aiplatform.knowledge.entity.KbBase;
import com.aiplatform.knowledge.mapper.KbBaseMapper;
import com.aiplatform.ontology.entity.Domain;
import com.aiplatform.ontology.mapper.DomainMapper;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.mapper.SysOrgMapper;
import com.aiplatform.system.service.SysOrgService;
import com.aiplatform.tool.dto.ToolCallFact;
import com.aiplatform.tool.entity.ToolDef;
import com.aiplatform.tool.service.ToolService;
import com.aiplatform.workflow.entity.WorkflowDef;
import com.aiplatform.workflow.mapper.WorkflowDefMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.*;

/**
 * 智能体配置管理 + 会话历史（数据范围沿用 RBAC 的 data_scope，与知识库一致：
 * ALL 全部 / ORG_AND_CHILD 本组织及下级 / ORG 本组织 / SELF 仅自己创建）。
 */
@Service
@RequiredArgsConstructor
public class AgentService {

    public static final String DEFAULT_SYSTEM_PROMPT =
            "你是一名企业知识与业务数据智能助手。\n"
            + "1. 优先依据绑定的知识库资料与本体数据回答，回答准确、简洁、有条理；\n"
            + "2. 资料未覆盖或不确定的内容要明确说明，不要编造；\n"
            + "3. 涉及实体、概念、制度、流程时，尽量说明它们之间的关系。";

    private static final int MAX_NAME = 64;
    private static final int MAX_DESC = 255;
    private static final int MAX_PROMPT = 8000;
    private static final int MIN_TOP_K = 1;
    private static final int MAX_TOP_K = 8;
    private static final int MIN_ONT_TOP_K = 1;
    private static final int MAX_ONT_TOP_K = 20;
    private static final int MAX_DOMAINS = 5;
    public static final String TOOL_MODE_AUTO = "AUTO";
    public static final String TOOL_MODE_MANUAL = "MANUAL";

    private final AgentMapper agentMapper;
    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final AiModelMapper aiModelMapper;
    private final DomainMapper domainMapper;
    private final KbBaseMapper kbBaseMapper;
    private final SysOrgMapper orgMapper;
    private final SysOrgService orgService;
    private final ToolService toolService;
    private final WorkflowDefMapper workflowDefMapper;
    private final ObjectMapper objectMapper;

    // ==================== 智能体配置 ====================

    public List<AgentVO> listAgents() {
        LoginUser cur = UserContext.require();
        List<Agent> all = agentMapper.listAll();
        Set<Long> visible = visibleOrgIds(cur);
        List<AgentVO> out = new ArrayList<>();
        for (Agent a : all) {
            if (visible != null && !visible.contains(a.getOrgId()) && !Objects.equals(cur.getUserId(), a.getCreatedBy())) {
                continue;
            }
            out.add(toVO(a));
        }
        return out;
    }

    @Transactional
    public AgentVO create(AgentReq req) {
        LoginUser cur = UserContext.require();
        Agent a = new Agent();
        apply(a, req, null);
        Long orgId = req.getOrgId() != null ? req.getOrgId() : cur.getOrgId();
        if (orgId == null) {
            throw new BizException("请选择所属组织");
        }
        Set<Long> visible = visibleOrgIds(cur);
        if (visible != null && !visible.contains(orgId)) {
            throw new BizException("只能把智能体建在自己的组织范围内");
        }
        if (orgMapper.get(orgId) == null) {
            throw new BizException("所属组织不存在");
        }
        Agent sameName = agentMapper.getByOrgAndName(orgId, a.getName());
        if (sameName != null) {
            throw new BizException("该组织下智能体名称已存在");
        }
        a.setOrgId(orgId);
        a.setCreatedBy(cur.getUserId());
        agentMapper.insert(a);
        return toVO(agentMapper.get(a.getId()));
    }

    @Transactional
    public AgentVO update(Long id, AgentReq req) {
        Agent old = requireVisibleAgent(id);
        Agent a = new Agent();
        apply(a, req, old);
        Agent sameName = agentMapper.getByOrgAndName(old.getOrgId(), a.getName());
        if (sameName != null && !sameName.getId().equals(id)) {
            throw new BizException("该组织下智能体名称已存在");
        }
        a.setId(id);
        agentMapper.update(a);
        return toVO(agentMapper.get(id));
    }

    @Transactional
    public void delete(Long id) {
        Agent old = agentMapper.get(id);
        if (old == null) {
            throw new BizException("智能体不存在");
        }
        requireVisibleAgent(id);
        toolService.deleteLogsByAgent(id);
        messageMapper.deleteByAgent(id);
        conversationMapper.deleteByAgent(id);
        agentMapper.delete(id);
    }

    /** 配置页下拉选项：可用模型 / 可见知识库 / 本体域 */
    public Map<String, Object> options() {
        LoginUser cur = UserContext.require();
        List<Map<String, Object>> models = new ArrayList<>();
        for (AiModel m : aiModelMapper.listAll()) {
            if (!Integer.valueOf(1).equals(m.getStatus())) {
                continue;
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", m.getId());
            o.put("name", m.getName());
            o.put("provider", m.getProvider());
            o.put("model", m.getModel());
            o.put("isDefault", m.getIsDefault());
            models.add(o);
        }
        List<Map<String, Object>> kbs = new ArrayList<>();
        Set<Long> visible = visibleOrgIds(cur);
        for (KbBase b : kbBaseMapper.listAll()) {
            if (!Integer.valueOf(1).equals(b.getStatus())) {
                continue;
            }
            boolean ok = visible == null || visible.contains(b.getOrgId()) || Objects.equals(cur.getUserId(), b.getCreatedBy());
            if (!ok) {
                continue;
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", b.getId());
            o.put("name", b.getName());
            kbs.add(o);
        }
        List<Map<String, Object>> domains = new ArrayList<>();
        for (Domain d : domainMapper.list()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", d.getId());
            o.put("name", d.getName());
            domains.add(o);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("models", models);
        res.put("kbs", kbs);
        res.put("domains", domains);
        res.put("tools", toolService.enabledVisibleOptions());
        return res;
    }

    // ==================== 会话历史 ====================

    public List<ConversationVO> listConversations(Long agentId) {
        LoginUser cur = UserContext.require();
        requireVisibleAgent(agentId);
        List<ConversationVO> out = new ArrayList<>();
        for (AgentConversation c : conversationMapper.listByAgentAndUser(agentId, cur.getUserId())) {
            ConversationVO vo = new ConversationVO();
            vo.setId(c.getId());
            vo.setAgentId(c.getAgentId());
            vo.setTitle(c.getTitle());
            vo.setSummary(c.getSummary());
            vo.setCreatedAt(c.getCreatedAt());
            vo.setUpdatedAt(c.getUpdatedAt());
            out.add(vo);
        }
        return out;
    }

    public List<AgentMessageVO> listMessages(Long conversationId) {
        LoginUser cur = UserContext.require();
        AgentConversation c = requireOwnConversation(conversationId, cur);
        List<AgentMessageVO> out = new ArrayList<>();
        for (AgentMessage m : messageMapper.listByConversation(c.getId())) {
            out.add(toMessageVO(m));
        }
        return out;
    }

    @Transactional
    public void deleteConversation(Long conversationId) {
        LoginUser cur = UserContext.require();
        AgentConversation c = requireOwnConversation(conversationId, cur);
        toolService.deleteLogsByConversation(c.getId());
        messageMapper.deleteByConversation(c.getId());
        conversationMapper.delete(c.getId());
    }

    // ==================== 校验 / 工具 ====================

    public Agent requireVisibleAgent(Long id) {
        LoginUser cur = UserContext.require();
        if (id == null) {
            throw new BizException("请先选择智能体");
        }
        Agent a = agentMapper.get(id);
        if (a == null) {
            throw new BizException("智能体不存在");
        }
        Set<Long> visible = visibleOrgIds(cur);
        boolean ok = visible == null || visible.contains(a.getOrgId()) || Objects.equals(cur.getUserId(), a.getCreatedBy());
        if (!ok) {
            throw new BizException("无权访问该智能体");
        }
        return a;
    }

    public AgentConversation requireOwnConversation(Long conversationId, LoginUser cur) {
        AgentConversation c = conversationId == null ? null : conversationMapper.get(conversationId);
        if (c == null || !Objects.equals(c.getUserId(), cur.getUserId())) {
            throw new BizException("会话不存在或无权访问");
        }
        return c;
    }

    public List<Long> parseKbIds(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            List<Long> ids = objectMapper.readValue(json, new TypeReference<List<Long>>() {});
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

    private void apply(Agent a, AgentReq req, Agent old) {
        if (req == null) {
            throw new BizException("缺少智能体配置");
        }
        String name = req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty()) {
            throw new BizException("请填写智能体名称");
        }
        if (name.length() > MAX_NAME) {
            throw new BizException("智能体名称不能超过 " + MAX_NAME + " 字");
        }
        String desc = req.getDescription() == null ? null : req.getDescription().trim();
        if (desc != null && desc.length() > MAX_DESC) {
            throw new BizException("简介不能超过 " + MAX_DESC + " 字");
        }
        String prompt = req.getSystemPrompt() == null ? "" : req.getSystemPrompt().trim();
        if (prompt.isEmpty()) {
            prompt = old != null && StringUtils.hasText(old.getSystemPrompt()) ? old.getSystemPrompt() : DEFAULT_SYSTEM_PROMPT;
        }
        if (prompt.length() > MAX_PROMPT) {
            throw new BizException("系统提示词不能超过 " + MAX_PROMPT + " 字");
        }
        Long modelId = req.getModelId();
        if (modelId != null) {
            AiModel model = aiModelMapper.get(modelId);
            if (model == null) {
                throw new BizException("所选对话模型不存在");
            }
            if (!Integer.valueOf(1).equals(model.getStatus())) {
                throw new BizException("所选对话模型已停用");
            }
        }
        // 绑定本体域：优先 domainIds（多选）；未传时兼容旧 domainId 单值；null 均表示清空绑定
        List<Long> domainIds = new ArrayList<>();
        if (req.getDomainIds() != null) {
            for (Long did : req.getDomainIds()) {
                if (did == null || domainIds.contains(did)) {
                    continue;
                }
                if (domainIds.size() >= MAX_DOMAINS) {
                    throw new BizException("最多绑定 " + MAX_DOMAINS + " 个本体域");
                }
                if (domainMapper.get(did) == null) {
                    throw new BizException("所选本体域不存在（id=" + did + "）");
                }
                domainIds.add(did);
            }
        } else if (req.getDomainId() != null) {
            if (domainMapper.get(req.getDomainId()) == null) {
                throw new BizException("所选本体域不存在");
            }
            domainIds.add(req.getDomainId());
        }
        List<Long> kbIds = new ArrayList<>();
        if (req.getKbIds() != null) {
            for (Long kbId : req.getKbIds()) {
                if (kbId == null || kbIds.contains(kbId)) {
                    continue;
                }
                KbBase b = kbBaseMapper.get(kbId);
                if (b == null) {
                    throw new BizException("绑定的知识库不存在（id=" + kbId + "）");
                }
                LoginUser cur = UserContext.require();
                Set<Long> visible = visibleOrgIds(cur);
                boolean ok = visible == null || visible.contains(b.getOrgId()) || Objects.equals(cur.getUserId(), b.getCreatedBy());
                if (!ok) {
                    throw new BizException("无权绑定知识库「" + b.getName() + "」");
                }
                kbIds.add(kbId);
            }
        }
        int topK = req.getTopK() == null ? (old != null && old.getTopK() != null ? old.getTopK() : 4) : req.getTopK();
        if (topK < MIN_TOP_K || topK > MAX_TOP_K) {
            throw new BizException("知识库召回数需在 " + MIN_TOP_K + "~" + MAX_TOP_K + " 之间");
        }
        int ontTopK = req.getOntTopK() == null ? (old != null && old.getOntTopK() != null ? old.getOntTopK() : 8) : req.getOntTopK();
        if (ontTopK < MIN_ONT_TOP_K || ontTopK > MAX_ONT_TOP_K) {
            throw new BizException("本体召回数需在 " + MIN_ONT_TOP_K + "~" + MAX_ONT_TOP_K + " 之间");
        }
        int status = req.getStatus() == null ? (old != null && old.getStatus() != null ? old.getStatus() : 1) : req.getStatus();
        if (status != 0 && status != 1) {
            throw new BizException("状态只能是 1（启用）或 0（停用）");
        }
        List<Long> toolIds = new ArrayList<>();
        if (req.getToolIds() != null) {
            for (Long tid : req.getToolIds()) {
                if (tid == null || toolIds.contains(tid)) {
                    continue;
                }
                toolService.requireBindableTool(tid);
                toolIds.add(tid);
            }
        }
        String toolModeRaw = req.getToolMode() == null
                ? (old != null && StringUtils.hasText(old.getToolMode()) ? old.getToolMode() : TOOL_MODE_AUTO)
                : req.getToolMode().trim().toUpperCase(Locale.ROOT);
        String toolMode = TOOL_MODE_MANUAL.equals(toolModeRaw) ? TOOL_MODE_MANUAL
                : (TOOL_MODE_AUTO.equals(toolModeRaw) ? TOOL_MODE_AUTO : null);
        if (toolMode == null) {
            throw new BizException("工具调用方式只能是 AUTO（自动）或 MANUAL（人工引用）");
        }
        a.setName(name);
        a.setDescription(desc == null || desc.isEmpty() ? null : desc);
        a.setSystemPrompt(prompt);
        a.setModelId(modelId);
        a.setKbIds(writeKbIds(kbIds));
        a.setDomainId(domainIds.isEmpty() ? null : domainIds.get(0));
        a.setDomainIds(writeIds(domainIds));
        a.setToolIds(writeIds(toolIds));
        a.setToolMode(toolMode);
        // 工作流型智能体：绑定工作流（null 表示解绑，回到常规 RAG 智能体）；需在校验过的可见范围内
        Long workflowId = req.getWorkflowId();
        if (workflowId != null) {
            WorkflowDef wf = workflowDefMapper.get(workflowId);
            if (wf == null) {
                throw new BizException("绑定的工作流不存在（id=" + workflowId + "）");
            }
            LoginUser cur = UserContext.require();
            Set<Long> visible = visibleOrgIds(cur);
            boolean ok = visible == null || visible.contains(wf.getOrgId())
                    || Objects.equals(cur.getUserId(), wf.getCreatedBy());
            if (!ok) {
                throw new BizException("无权绑定工作流「" + wf.getName() + "」");
            }
        }
        a.setWorkflowId(workflowId);
        a.setTopK(topK);
        a.setOntTopK(ontTopK);
        a.setStatus(status);
    }

    private String writeKbIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(ids);
        } catch (Exception e) {
            throw new BizException("知识库绑定格式不合法");
        }
    }

    private String writeIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(ids);
        } catch (Exception e) {
            throw new BizException("绑定格式不合法");
        }
    }

    /** 解析智能体绑定的本体域列表：优先 domain_ids，缺失时回退旧的 domain_id 单值 */
    public List<Long> parseDomainIds(Agent a) {
        if (a == null) {
            return new ArrayList<>();
        }
        List<Long> ids = parseIds(a.getDomainIds());
        if (ids.isEmpty() && a.getDomainId() != null) {
            ids.add(a.getDomainId());
        }
        return ids;
    }

    public List<Long> parseIds(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            List<Long> ids = objectMapper.readValue(json, new TypeReference<List<Long>>() {});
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

    public AgentVO toVO(Agent a) {
        AgentVO vo = new AgentVO();
        vo.setId(a.getId());
        vo.setOrgId(a.getOrgId());
        SysOrg org = a.getOrgId() == null ? null : orgMapper.get(a.getOrgId());
        if (org != null) {
            vo.setOrgName(org.getName());
        }
        vo.setName(a.getName());
        vo.setDescription(a.getDescription());
        vo.setSystemPrompt(a.getSystemPrompt());
        vo.setModelId(a.getModelId());
        if (a.getModelId() != null) {
            AiModel m = aiModelMapper.get(a.getModelId());
            if (m != null) {
                vo.setModelName(m.getName());
            }
        }
        List<Long> kbIds = parseKbIds(a.getKbIds());
        List<String> kbNames = new ArrayList<>();
        for (Long kbId : kbIds) {
            KbBase b = kbBaseMapper.get(kbId);
            kbNames.add(b != null ? b.getName() : ("已删除#" + kbId));
        }
        vo.setKbIds(kbIds);
        vo.setKbNames(kbNames);
        List<Long> domainIds = parseDomainIds(a);
        List<String> domainNames = new ArrayList<>();
        for (Long did : domainIds) {
            Domain d = domainMapper.get(did);
            domainNames.add(d != null ? d.getName() : ("已删除#" + did));
        }
        vo.setDomainIds(domainIds);
        vo.setDomainNames(domainNames);
        vo.setDomainId(domainIds.isEmpty() ? null : domainIds.get(0));
        vo.setWorkflowId(a.getWorkflowId());
        if (a.getWorkflowId() != null) {
            WorkflowDef wf = workflowDefMapper.get(a.getWorkflowId());
            vo.setWorkflowName(wf != null ? wf.getName() : ("已删除#" + a.getWorkflowId()));
        }
        if (!domainNames.isEmpty()) {
            vo.setDomainName(String.join("、", domainNames));
        }
        List<Long> toolIds = parseIds(a.getToolIds());
        List<String> toolNames = new ArrayList<>();
        for (Long tid : toolIds) {
            ToolDef t = toolService.getById(tid);
            toolNames.add(t != null ? t.getName() : ("已删除#" + tid));
        }
        vo.setToolIds(toolIds);
        vo.setToolNames(toolNames);
        vo.setToolMode(TOOL_MODE_MANUAL.equalsIgnoreCase(a.getToolMode()) ? TOOL_MODE_MANUAL : TOOL_MODE_AUTO);
        vo.setTopK(a.getTopK());
        vo.setOntTopK(a.getOntTopK());
        vo.setStatus(a.getStatus());
        vo.setCreatedAt(a.getCreatedAt());
        vo.setUpdatedAt(a.getUpdatedAt());
        return vo;
    }

    public AgentMessageVO toMessageVO(AgentMessage m) {
        AgentMessageVO vo = new AgentMessageVO();
        vo.setId(m.getId());
        vo.setRole(m.getRole());
        vo.setContent(m.getContent());
        vo.setModel(m.getModel());
        vo.setModelName(m.getModelName());
        vo.setPromptTokens(m.getPromptTokens());
        vo.setCompletionTokens(m.getCompletionTokens());
        vo.setCreatedAt(m.getCreatedAt());
        vo.setKbHits(parseHits(m.getRefsJson()));
        vo.setToolCalls(parseToolCalls(m.getToolCallsJson()));
        List<Long> refToolIds = parseIds(m.getRefToolIds());
        List<String> refToolNames = new ArrayList<>();
        for (Long tid : refToolIds) {
            ToolDef t = toolService.getById(tid);
            refToolNames.add(t != null ? t.getName() : ("已删除#" + tid));
        }
        vo.setToolRefIds(refToolIds);
        vo.setToolRefNames(refToolNames);
        OntFacts facts = parseFacts(m.getFactsJson());
        if (facts != null) {
            vo.setDomainId(facts.getDomainId());
            vo.setDomainName(facts.getDomainName());
            vo.setOntInstances(facts.getInstances() == null ? List.of() : facts.getInstances());
            vo.setOntEdges(facts.getEdges() == null ? List.of() : facts.getEdges());
        } else {
            vo.setOntInstances(List.of());
            vo.setOntEdges(List.of());
        }
        return vo;
    }

    private List<SearchHitVO> parseHits(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            List<SearchHitVO> list = objectMapper.readValue(json, new TypeReference<List<SearchHitVO>>() {});
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<ToolCallFact> parseToolCalls(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            List<ToolCallFact> list = objectMapper.readValue(json, new TypeReference<List<ToolCallFact>>() {});
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private OntFacts parseFacts(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, OntFacts.class);
        } catch (Exception e) {
            return null;
        }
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
