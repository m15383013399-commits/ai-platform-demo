package com.aiplatform.workflow.service;

import com.aiplatform.ai.entity.AiModel;
import com.aiplatform.ai.mapper.AiModelMapper;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.entity.KbBase;
import com.aiplatform.knowledge.mapper.KbBaseMapper;
import com.aiplatform.ontology.entity.Domain;
import com.aiplatform.ontology.mapper.DomainMapper;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.entity.SysRole;
import com.aiplatform.system.entity.SysUser;
import com.aiplatform.system.mapper.SysOrgMapper;
import com.aiplatform.system.mapper.SysRoleMapper;
import com.aiplatform.system.mapper.SysUserMapper;
import com.aiplatform.system.service.AuthService;
import com.aiplatform.system.service.SysOrgService;
import com.aiplatform.tool.dto.ToolParam;
import com.aiplatform.tool.dto.ToolVO;
import com.aiplatform.tool.service.ToolService;
import com.aiplatform.workflow.dto.*;
import com.aiplatform.workflow.entity.WorkflowDef;
import com.aiplatform.workflow.entity.WorkflowRun;
import com.aiplatform.workflow.mapper.WorkflowApprovalMapper;
import com.aiplatform.workflow.mapper.WorkflowDefMapper;
import com.aiplatform.workflow.mapper.WorkflowRunMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * 工作流配置管理（CRUD / 发布 / 开放 API 密钥）与运行入口。
 * 数据范围与知识库 / 智能体一致：ALL 全部 / ORG_AND_CHILD 本组织及下级 / ORG 本组织 / SELF 仅自己创建，创建人始终可见。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowService {

    public static final int STATUS_DRAFT = 0;
    public static final int STATUS_PUBLISHED = 1;
    public static final int STATUS_DISABLED = 2;

    private static final String CODE_REGEX = "^[A-Za-z][A-Za-z0-9_]{1,39}$";
    private static final int MAX_NAME = 64;
    private static final int MAX_DESC = 500;
    private static final int MAX_RUN_LIST = 100;

    private final WorkflowDefMapper defMapper;
    private final WorkflowRunMapper runMapper;
    private final WorkflowApprovalMapper approvalMapper;
    private final WorkflowEngine engine;
    private final SysOrgMapper orgMapper;
    private final SysOrgService orgService;
    private final SysRoleMapper roleMapper;
    private final SysUserMapper userMapper;
    private final AiModelMapper aiModelMapper;
    private final KbBaseMapper kbBaseMapper;
    private final DomainMapper domainMapper;
    private final ToolService toolService;
    private final AuthService authService;
    private final ObjectMapper objectMapper;

    // ==================== 配置管理 ====================

    public List<WorkflowVO> list() {
        LoginUser cur = UserContext.require();
        Set<Long> visible = visibleOrgIds(cur);
        List<WorkflowVO> out = new ArrayList<>();
        for (WorkflowDef wf : defMapper.listAll()) {
            if (visible != null && !visible.contains(wf.getOrgId())
                    && !Objects.equals(cur.getUserId(), wf.getCreatedBy())) {
                continue;
            }
            out.add(toVO(wf));
        }
        return out;
    }

    public WorkflowVO detail(Long id) {
        return toVO(requireVisible(id));
    }

    /** 画布配置下拉：可用模型 / 可见知识库 / 本体域 / 可见启用的工具（含参数定义） */
    public Map<String, Object> options() {
        LoginUser cur = UserContext.require();
        List<Map<String, Object>> models = new ArrayList<>();
        for (AiModel m : aiModelMapper.listAll()) {
            if (!Integer.valueOf(1).equals(m.getStatus()) || !StringUtils.hasText(m.getApiKey())) {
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
        Set<Long> visible = visibleOrgIds(cur);
        List<Map<String, Object>> kbs = new ArrayList<>();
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
        List<Map<String, Object>> tools = new ArrayList<>();
        for (ToolVO t : toolService.list()) {
            if (!Integer.valueOf(1).equals(t.getStatus())) {
                continue;
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", t.getId());
            o.put("code", t.getCode());
            o.put("name", t.getName());
            o.put("type", t.getType());
            o.put("description", t.getDescription());
            List<Map<String, Object>> params = new ArrayList<>();
            if (t.getParams() != null) {
                for (ToolParam p : t.getParams()) {
                    if (p == null || !StringUtils.hasText(p.getName())) {
                        continue;
                    }
                    Map<String, Object> po = new LinkedHashMap<>();
                    po.put("name", p.getName());
                    po.put("type", StringUtils.hasText(p.getType()) ? p.getType() : "string");
                    po.put("description", p.getDescription());
                    po.put("required", Boolean.TRUE.equals(p.getRequired()));
                    params.add(po);
                }
            }
            o.put("params", params);
            tools.add(o);
        }
        // 审批角色下拉（启用的角色）
        List<Map<String, Object>> roles = new ArrayList<>();
        for (SysRole r : roleMapper.listAll()) {
            if (!Integer.valueOf(1).equals(r.getStatus())) {
                continue;
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("code", r.getCode());
            o.put("name", r.getName());
            roles.add(o);
        }
        // 子工作流节点下拉：可见且已发布的工作流
        List<Map<String, Object>> workflows = new ArrayList<>();
        for (WorkflowDef wf : defMapper.listAll()) {
            if (!Integer.valueOf(1).equals(wf.getStatus())) {
                continue;
            }
            boolean ok = visible == null || visible.contains(wf.getOrgId())
                    || Objects.equals(cur.getUserId(), wf.getCreatedBy());
            if (!ok) {
                continue;
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", wf.getId());
            o.put("code", wf.getCode());
            o.put("name", wf.getName());
            workflows.add(o);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("models", models);
        res.put("kbs", kbs);
        res.put("domains", domains);
        res.put("tools", tools);
        res.put("roles", roles);
        res.put("workflows", workflows);
        return res;
    }

    @Transactional
    public WorkflowVO create(WorkflowReq req) {
        LoginUser cur = UserContext.require();
        if (req == null) {
            throw new BizException("缺少工作流配置");
        }
        String name = req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty()) {
            throw new BizException("请填写工作流名称");
        }
        if (name.length() > MAX_NAME) {
            throw new BizException("工作流名称不能超过 " + MAX_NAME + " 字");
        }
        String desc = req.getDescription() == null ? null : req.getDescription().trim();
        if (desc != null && desc.length() > MAX_DESC) {
            throw new BizException("简介不能超过 " + MAX_DESC + " 字");
        }
        String code;
        if (StringUtils.hasText(req.getCode())) {
            code = req.getCode().trim();
            if (!code.matches(CODE_REGEX)) {
                throw new BizException("编码需以字母开头，仅字母数字下划线，长度 2~40 位");
            }
        } else {
            code = "wf_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        }
        if (defMapper.getByCode(code) != null) {
            throw new BizException("工作流编码已存在：" + code);
        }
        Long orgId = req.getOrgId() != null ? req.getOrgId() : cur.getOrgId();
        if (orgId == null) {
            throw new BizException("请选择所属组织");
        }
        Set<Long> visible = visibleOrgIds(cur);
        if (visible != null && !visible.contains(orgId)) {
            throw new BizException("只能把工作流建在自己的组织范围内");
        }
        if (orgMapper.get(orgId) == null) {
            throw new BizException("所属组织不存在");
        }
        String graphJson = normalizeGraph(req.getGraphJson(), true);
        WorkflowDef wf = new WorkflowDef();
        wf.setOrgId(orgId);
        wf.setCode(code);
        wf.setName(name);
        wf.setDescription(desc);
        wf.setGraphJson(graphJson);
        wf.setStatus(STATUS_DRAFT);
        wf.setCreatedBy(cur.getUserId());
        defMapper.insert(wf);
        return toVO(defMapper.get(wf.getId()));
    }

    @Transactional
    public WorkflowVO update(Long id, WorkflowReq req) {
        WorkflowDef old = requireVisible(id);
        if (req == null) {
            throw new BizException("缺少工作流配置");
        }
        String name = req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty()) {
            throw new BizException("请填写工作流名称");
        }
        if (name.length() > MAX_NAME) {
            throw new BizException("工作流名称不能超过 " + MAX_NAME + " 字");
        }
        String desc = req.getDescription() == null ? null : req.getDescription().trim();
        if (desc != null && desc.length() > MAX_DESC) {
            throw new BizException("简介不能超过 " + MAX_DESC + " 字");
        }
        String graphJson = req.getGraphJson() == null ? old.getGraphJson() : normalizeGraph(req.getGraphJson(), true);
        WorkflowDef wf = new WorkflowDef();
        wf.setId(id);
        wf.setName(name);
        wf.setDescription(desc);
        wf.setGraphJson(graphJson);
        defMapper.update(wf);
        return toVO(defMapper.get(id));
    }

    @Transactional
    public void delete(Long id) {
        requireVisible(id);
        approvalMapper.deleteByWorkflow(id);
        runMapper.deleteByWorkflow(id);
        defMapper.delete(id);
    }

    /** 发布：校验图完整（含配置结构检查）后置为已发布并生成 API Key（已有则保留） */
    @Transactional
    public WorkflowVO publish(Long id) {
        WorkflowDef wf = requireVisible(id);
        engine.validateGraph(engine.parseGraph(wf.getGraphJson()), false);
        defMapper.updateStatus(id, STATUS_PUBLISHED);
        if (!StringUtils.hasText(wf.getApiKey())) {
            defMapper.updateApiKey(id, newApiKey());
        }
        return toVO(defMapper.get(id));
    }

    @Transactional
    public WorkflowVO unpublish(Long id) {
        requireVisible(id);
        defMapper.updateStatus(id, STATUS_DISABLED);
        return toVO(defMapper.get(id));
    }

    @Transactional
    public WorkflowVO resetKey(Long id) {
        requireVisible(id);
        defMapper.updateApiKey(id, newApiKey());
        return toVO(defMapper.get(id));
    }

    // ==================== 运行 ====================

    /** 页面试运行：草稿 / 已发布可运行，已停用不可运行 */
    public WorkflowRunVO run(Long id, WorkflowRunReq req) {
        WorkflowDef wf = requireVisible(id);
        if (wf.getStatus() != null && wf.getStatus() == STATUS_DISABLED) {
            throw new BizException("工作流已停用，请先重新发布后再运行");
        }
        return engine.run(wf, req, WorkflowEngine.SOURCE_PAGE);
    }

    /** 开放 API 运行：校验编码 / 发布状态 / API Key，以工作流创建人身份执行（数据范围与创建人一致） */
    public WorkflowRunVO runOpen(String code, String apiKey, WorkflowRunReq req) {
        if (!StringUtils.hasText(code) || !StringUtils.hasText(apiKey)) {
            throw new BizException("缺少工作流编码或 API Key");
        }
        WorkflowDef wf = defMapper.getByCode(code.trim());
        if (wf == null) {
            throw new BizException("工作流不存在或未发布");
        }
        if (wf.getStatus() == null || wf.getStatus() != STATUS_PUBLISHED) {
            throw new BizException("工作流未发布或已停用");
        }
        if (!StringUtils.hasText(wf.getApiKey()) || !MessageDigest.isEqual(
                wf.getApiKey().getBytes(StandardCharsets.UTF_8),
                apiKey.trim().getBytes(StandardCharsets.UTF_8))) {
            throw new BizException("API Key 无效");
        }
        if (wf.getCreatedBy() == null) {
            throw new BizException("工作流缺少创建人，无法执行");
        }
        LoginUser owner = authService.loadLoginUser(wf.getCreatedBy(), "open-api");
        LoginUser prev = UserContext.get();
        UserContext.set(owner);
        try {
            WorkflowRunVO vo = engine.run(wf, req, WorkflowEngine.SOURCE_API);
            if (WorkflowEngine.STATUS_ERROR.equals(vo.getStatus())) {
                throw new BizException("工作流执行失败：" + (vo.getErrorMsg() == null ? "未知错误" : vo.getErrorMsg()));
            }
            return vo;
        } finally {
            if (prev != null) {
                UserContext.set(prev);
            } else {
                UserContext.clear();
            }
        }
    }

    /** 智能体对话调用工作流（source=AGENT，以当前提问用户身份执行并校验可见性） */
    public WorkflowRunVO runByAgent(Long workflowId, String question) {
        if (workflowId == null) {
            throw new BizException("智能体未绑定工作流");
        }
        WorkflowDef wf = requireVisible(workflowId);
        if (wf.getStatus() != null && wf.getStatus() == STATUS_DISABLED) {
            throw new BizException("绑定的工作流已停用，请先在「工作流」页重新发布");
        }
        WorkflowRunReq r = new WorkflowRunReq();
        r.setQuestion(question);
        return engine.run(wf, r, WorkflowEngine.SOURCE_AGENT);
    }

    public List<WorkflowRunVO> listRuns(Long workflowId, Integer limit) {
        requireVisible(workflowId);
        int lim = limit == null ? 30 : Math.max(1, Math.min(limit, MAX_RUN_LIST));
        List<WorkflowRunVO> out = new ArrayList<>();
        for (WorkflowRun r : runMapper.listByWorkflow(workflowId, lim)) {
            out.add(engine.toRunVO(r));
        }
        return out;
    }

    public WorkflowRunVO getRun(Long runId) {
        WorkflowRun r = runId == null ? null : runMapper.get(runId);
        if (r == null) {
            throw new BizException("运行记录不存在");
        }
        requireVisible(r.getWorkflowId());
        return engine.toRunVO(r);
    }

    // ==================== 校验 / 工具 ====================

    public WorkflowDef requireVisible(Long id) {
        LoginUser cur = UserContext.require();
        if (id == null) {
            throw new BizException("请先选择工作流");
        }
        WorkflowDef wf = defMapper.get(id);
        if (wf == null) {
            throw new BizException("工作流不存在");
        }
        Set<Long> visible = visibleOrgIds(cur);
        boolean ok = visible == null || visible.contains(wf.getOrgId()) || Objects.equals(cur.getUserId(), wf.getCreatedBy());
        if (!ok) {
            throw new BizException("无权访问该工作流");
        }
        return wf;
    }

    private String normalizeGraph(String graphJson, boolean validate) {
        String json = graphJson;
        if (!StringUtils.hasText(json)) {
            json = "{\"nodes\":[],\"edges\":[]}";
        }
        WorkflowGraph g = engine.parseGraph(json);
        if (validate) {
            engine.validateGraph(g, true);
        }
        try {
            return objectMapper.writeValueAsString(g);
        } catch (Exception e) {
            throw new BizException("工作流图序列化失败");
        }
    }

    private String newApiKey() {
        return "wf_" + UUID.randomUUID().toString().replace("-", "");
    }

    private WorkflowVO toVO(WorkflowDef wf) {
        WorkflowVO vo = new WorkflowVO();
        vo.setId(wf.getId());
        vo.setOrgId(wf.getOrgId());
        SysOrg org = wf.getOrgId() == null ? null : orgMapper.get(wf.getOrgId());
        if (org != null) {
            vo.setOrgName(org.getName());
        }
        vo.setCode(wf.getCode());
        vo.setName(wf.getName());
        vo.setDescription(wf.getDescription());
        vo.setGraphJson(wf.getGraphJson());
        vo.setStatus(wf.getStatus());
        vo.setApiKey(wf.getApiKey());
        vo.setCreatedBy(wf.getCreatedBy());
        if (wf.getCreatedBy() != null) {
            SysUser u = userMapper.get(wf.getCreatedBy());
            if (u != null) {
                vo.setCreatedByName(StringUtils.hasText(u.getRealName()) ? u.getRealName() : u.getUsername());
            }
        }
        vo.setCreatedAt(wf.getCreatedAt());
        vo.setUpdatedAt(wf.getUpdatedAt());
        return vo;
    }

    /** null 表示不限（ADMIN 或 ALL）；ORG_AND_CHILD 本组织及下级；SELF 返回空集（只看自己创建） */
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
