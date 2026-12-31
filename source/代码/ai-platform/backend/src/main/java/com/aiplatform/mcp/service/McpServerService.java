package com.aiplatform.mcp.service;

import com.aiplatform.agent.entity.Agent;
import com.aiplatform.agent.mapper.AgentMapper;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.mcp.dto.McpServerReq;
import com.aiplatform.mcp.dto.McpServerVO;
import com.aiplatform.mcp.dto.McpSyncVO;
import com.aiplatform.mcp.dto.McpTestVO;
import com.aiplatform.mcp.entity.McpServer;
import com.aiplatform.mcp.mapper.McpServerMapper;
import com.aiplatform.ontology.service.DsCrypto;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.mapper.SysOrgMapper;
import com.aiplatform.system.service.SysOrgService;
import com.aiplatform.tool.dto.ToolHeader;
import com.aiplatform.tool.entity.ToolDef;
import com.aiplatform.tool.mapper.ToolDefMapper;
import com.aiplatform.tool.service.ToolHttpGuard;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * MCP 服务管理：服务配置（认证信息 AES-GCM 加密存储）、连接测试、工具同步（tools/list → tool_def type=MCP）。
 * 数据范围与工具一致：按组织可见性 + 创建人；同步出的工具归属服务所属组织，可由智能体 / 工作流直接绑定。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class McpServerService {

    public static final String TYPE_MCP = "MCP";
    public static final String AUTH_NONE = "NONE";
    public static final String AUTH_BEARER = "BEARER";
    public static final String AUTH_HEADER = "HEADER";

    private static final Set<String> AUTH_TYPES = Set.of(AUTH_NONE, AUTH_BEARER, AUTH_HEADER);
    private static final Set<String> RESERVED_HEADERS = Set.of("content-type", "accept", "mcp-session-id",
            "mcp-protocol-version", "content-length", "host", "connection");
    private static final String ENC_PREFIX = "enc:v1:";
    private static final String MASKED_VALUE = "••••••••";
    private static final int MAX_HEADERS = 20;
    private static final int MAX_SYNC_TOOLS = 200;
    private static final int MAX_PARAMS = 40;

    private final McpServerMapper serverMapper;
    private final ToolDefMapper toolMapper;
    private final AgentMapper agentMapper;
    private final McpClient client;
    private final DsCrypto dsCrypto;
    private final ToolHttpGuard httpGuard;
    private final SysOrgMapper orgMapper;
    private final SysOrgService orgService;
    private final ObjectMapper om;

    // ==================== 服务配置管理 ====================

    public List<McpServerVO> list() {
        LoginUser cur = UserContext.require();
        Set<Long> visible = visibleOrgIds(cur);
        List<McpServerVO> out = new ArrayList<>();
        for (McpServer s : serverMapper.listAll()) {
            if (canSee(s, cur, visible)) {
                out.add(toVO(s));
            }
        }
        return out;
    }

    public McpServerVO create(McpServerReq req) {
        LoginUser cur = UserContext.require();
        McpServer s = buildServer(req, null, cur);
        if (serverMapper.getByName(s.getName()) != null) {
            throw new BizException("MCP 服务名称已存在：" + s.getName());
        }
        s.setCreatedBy(cur.getUserId());
        serverMapper.insert(s);
        return toVO(serverMapper.get(s.getId()));
    }

    public McpServerVO update(Long id, McpServerReq req) {
        LoginUser cur = UserContext.require();
        McpServer old = requireVisible(id);
        McpServer s = buildServer(req, old, cur);
        McpServer same = serverMapper.getByName(s.getName());
        if (same != null && !same.getId().equals(id)) {
            throw new BizException("MCP 服务名称已存在：" + s.getName());
        }
        s.setId(id);
        serverMapper.update(s);
        return toVO(serverMapper.get(id));
    }

    /** 删除服务：同步删除其工具，并解除智能体对这些工具的绑定 */
    public void delete(Long id) {
        requireVisible(id);
        for (ToolDef t : toolMapper.listByServer(id)) {
            toolMapper.delete(t.getId());
            for (Agent a : agentMapper.listAll()) {
                List<Long> ids = parseIds(a.getToolIds());
                if (ids.remove(t.getId())) {
                    agentMapper.updateToolIds(a.getId(), ids.isEmpty() ? null : writeJson(ids));
                }
            }
        }
        serverMapper.delete(id);
    }

    // ==================== 测试 / 同步 ====================

    /** 测试草稿配置（不落库）；req.id 非空时复用已保存的令牌 / 请求头 */
    public McpTestVO test(McpServerReq req) {
        long start = System.currentTimeMillis();
        McpTestVO vo = new McpTestVO();
        try {
            UserContext.require();
            if (req == null) {
                throw new BizException("缺少 MCP 服务配置");
            }
            McpServer old = req.getId() == null ? null : requireVisible(req.getId());
            McpServer s = new McpServer();
            s.setId(old == null ? null : old.getId());
            s.setOrgId(old == null ? authOrgId(req.getOrgId()) : old.getOrgId());
            s.setName(StringUtils.hasText(req.getName()) ? req.getName().trim() : "testing");
            s.setEndpoint(req.getEndpoint() == null ? "" : req.getEndpoint().trim());
            s.setTransport(McpClient.TRANSPORT_HTTP);
            s.setAuthType(normalizeAuthType(req.getAuthType()));
            s.setAuthEnc(resolveAuth(req, old));
            s.setStatus(1);
            doTest(s, vo);
        } catch (Exception e) {
            vo.setOk(false);
            vo.setMessage(errMsg(e));
        }
        vo.setDurationMs((int) (System.currentTimeMillis() - start));
        return vo;
    }

    /** 测试已保存的服务 */
    public McpTestVO testById(Long id) {
        McpServer s = requireVisible(id);
        long start = System.currentTimeMillis();
        McpTestVO vo = new McpTestVO();
        doTest(s, vo);
        vo.setDurationMs((int) (System.currentTimeMillis() - start));
        return vo;
    }

    private void doTest(McpServer s, McpTestVO vo) {
        try {
            URI uri = requireEndpoint(s.getEndpoint());
            McpClient.Session session = client.open(uri, authHeaders(s));
            McpClient.InitInfo info = session.init();
            List<McpClient.ToolInfo> tools = session.listTools();
            vo.setOk(true);
            vo.setServerName(info.serverName);
            vo.setProtocolVersion(info.protocolVersion);
            vo.setToolCount(tools.size());
            String name = info.serverName == null ? "MCP 服务" : info.serverName
                    + (info.serverVersion == null ? "" : " " + info.serverVersion);
            vo.setMessage("连接成功：" + name + "，协议 " + (info.protocolVersion == null ? "未知" : info.protocolVersion)
                    + "，发现 " + tools.size() + " 个工具");
        } catch (Exception e) {
            vo.setOk(false);
            vo.setMessage(errMsg(e));
        }
    }

    /** 同步工具：tools/list → tool_def（新增 / 更新 / 服务端已不存在的停用） */
    public McpSyncVO sync(Long id) {
        McpServer s = requireVisible(id);
        if (!Integer.valueOf(1).equals(s.getStatus())) {
            throw new BizException("MCP 服务「" + s.getName() + "」已停用，请先启用后再同步");
        }
        try {
            URI uri = requireEndpoint(s.getEndpoint());
            McpClient.Session session = client.open(uri, authHeaders(s));
            List<McpClient.ToolInfo> tools = session.listTools();
            if (tools.size() > MAX_SYNC_TOOLS) {
                tools = new ArrayList<>(tools.subList(0, MAX_SYNC_TOOLS));
            }
            Map<String, ToolDef> existing = new HashMap<>();
            for (ToolDef t : toolMapper.listByServer(id)) {
                if (StringUtils.hasText(t.getRemoteName())) {
                    existing.put(t.getRemoteName(), t);
                }
            }
            int created = 0;
            int updated = 0;
            int disabled = 0;
            Set<String> seen = new LinkedHashSet<>();
            List<Map<String, Object>> brief = new ArrayList<>();
            for (McpClient.ToolInfo ti : tools) {
                if (!seen.add(ti.name)) {
                    continue;
                }
                ToolDef old = existing.get(ti.name);
                String schemaJson = schemaJson(ti.inputSchema);
                ToolDef t;
                if (old == null) {
                    t = new ToolDef();
                    t.setOrgId(s.getOrgId());
                    t.setCode(genCode(ti.name, null));
                    t.setType(TYPE_MCP);
                    t.setStatus(1);
                    t.setCreatedBy(s.getCreatedBy());
                    applyMcpFields(t, s, ti, schemaJson);
                    toolMapper.insert(t);
                    created++;
                } else {
                    t = old;
                    applyMcpFields(t, s, ti, schemaJson);
                    // 服务端重新出现的工具恢复启用；其余保持原有启用 / 停用状态
                    if (!Integer.valueOf(1).equals(t.getStatus())) {
                        t.setStatus(1);
                    }
                    toolMapper.update(t);
                    updated++;
                }
                Map<String, Object> b = new LinkedHashMap<>();
                b.put("id", t.getId());
                b.put("code", t.getCode());
                b.put("name", t.getName());
                b.put("remoteName", ti.name);
                b.put("status", t.getStatus());
                brief.add(b);
            }
            for (ToolDef old : existing.values()) {
                if (!seen.contains(old.getRemoteName()) && Integer.valueOf(1).equals(old.getStatus())) {
                    toolMapper.updateStatus(old.getId(), 0);
                    disabled++;
                }
            }
            serverMapper.updateSyncOk(id, LocalDateTime.now());
            McpSyncVO vo = new McpSyncVO();
            vo.setTotal(tools.size());
            vo.setCreated(created);
            vo.setUpdated(updated);
            vo.setDisabled(disabled);
            vo.setTools(brief);
            return vo;
        } catch (Exception e) {
            String msg = errMsg(e);
            try {
                serverMapper.updateSyncError(id, limit(msg, 500));
            } catch (Exception ignore) {
                // 记录失败不影响原错误提示
            }
            if (e instanceof BizException be) {
                throw be;
            }
            throw new BizException("同步失败：" + msg);
        }
    }

    // ==================== 供 ToolService 调用 ====================

    /** 校验并返回端点 URI（http/https + ToolHttpGuard 静态白名单 / 内网拦截） */
    public URI requireEndpoint(String endpoint) {
        String url = endpoint == null ? "" : endpoint.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new BizException("MCP 端点地址需以 http:// 或 https:// 开头");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (Exception e) {
            throw new BizException("MCP 端点地址不合法：" + url);
        }
        if (!StringUtils.hasText(uri.getHost())) {
            throw new BizException("MCP 端点地址缺少主机名");
        }
        httpGuard.validateConfigUrl(uri);
        return uri;
    }

    /** 解密并构造认证请求头（明文，仅在后端请求时使用） */
    public Map<String, String> authHeaders(McpServer s) {
        Map<String, String> out = new LinkedHashMap<>();
        if (s == null || !StringUtils.hasText(s.getAuthEnc())) {
            return out;
        }
        String type = normalizeAuthType(s.getAuthType());
        if (AUTH_NONE.equals(type)) {
            return out;
        }
        String plain;
        try {
            plain = decrypt(s.getAuthEnc());
        } catch (Exception e) {
            throw new BizException("MCP 认证信息解密失败，请检查加密密钥配置或重新填写认证信息");
        }
        if (AUTH_BEARER.equals(type)) {
            if (StringUtils.hasText(plain)) {
                out.put("Authorization", "Bearer " + plain);
            }
            return out;
        }
        for (ToolHeader h : parseStoredHeaders(plain)) {
            if (StringUtils.hasText(h.getName())) {
                out.put(h.getName().trim(), h.getValue() == null ? "" : h.getValue());
            }
        }
        return out;
    }

    // ==================== 内部：校验与转换 ====================

    private McpServer buildServer(McpServerReq req, McpServer old, LoginUser cur) {
        if (req == null) {
            throw new BizException("缺少 MCP 服务配置");
        }
        String name = req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty()) {
            throw new BizException("请填写服务名称");
        }
        if (name.length() > 64) {
            throw new BizException("服务名称不能超过 64 字");
        }
        String endpoint = req.getEndpoint() == null ? "" : req.getEndpoint().trim();
        if (endpoint.length() > 500) {
            throw new BizException("端点地址不能超过 500 字符");
        }
        requireEndpoint(endpoint);
        Long orgId = req.getOrgId() != null ? req.getOrgId() : (old != null ? old.getOrgId() : cur.getOrgId());
        Set<Long> visible = visibleOrgIds(cur);
        if (visible != null && !visible.contains(orgId)) {
            throw new BizException("只能把 MCP 服务建在自己的组织范围内");
        }
        if (visible != null && old != null && !visible.contains(old.getOrgId())) {
            throw new BizException("无权修改该 MCP 服务");
        }
        if (orgId == null) {
            throw new BizException("请选择所属组织");
        }
        if (orgMapper.get(orgId) == null) {
            throw new BizException("所属组织不存在");
        }
        int status = req.getStatus() == null ? (old == null ? 1 : old.getStatus()) : req.getStatus();
        if (status != 0 && status != 1) {
            throw new BizException("状态只能是 1（启用）或 0（停用）");
        }
        McpServer s = new McpServer();
        s.setOrgId(orgId);
        s.setName(name);
        s.setTransport(McpClient.TRANSPORT_HTTP);
        s.setEndpoint(endpoint);
        s.setAuthType(normalizeAuthType(req.getAuthType()));
        s.setAuthEnc(resolveAuth(req, old));
        s.setStatus(status);
        return s;
    }

    private Long authOrgId(Long orgId) {
        LoginUser cur = UserContext.require();
        return orgId != null ? orgId : cur.getOrgId();
    }

    private String normalizeAuthType(String authType) {
        String t = authType == null ? AUTH_NONE : authType.trim().toUpperCase(Locale.ROOT);
        if (!AUTH_TYPES.contains(t)) {
            throw new BizException("认证方式仅支持 NONE / BEARER / HEADER");
        }
        return t;
    }

    /** 生成 auth_enc 密文；未改动的令牌 / 请求头沿用旧值 */
    private String resolveAuth(McpServerReq req, McpServer old) {
        String type = normalizeAuthType(req.getAuthType());
        if (AUTH_NONE.equals(type)) {
            return "";
        }
        if (AUTH_BEARER.equals(type)) {
            String token = req.getToken() == null ? "" : req.getToken().trim();
            if (token.isEmpty()) {
                if (old != null && AUTH_BEARER.equals(old.getAuthType()) && StringUtils.hasText(old.getAuthEnc())) {
                    return old.getAuthEnc();
                }
                throw new BizException("请填写 Bearer 令牌");
            }
            if (token.length() > 4000) {
                throw new BizException("Bearer 令牌过长");
            }
            if (token.contains("\r") || token.contains("\n")) {
                throw new BizException("Bearer 令牌不能包含换行");
            }
            return ENC_PREFIX + enc(token);
        }
        // HEADER：按 name 合并旧值
        Map<String, String> oldValues = new HashMap<>();
        if (old != null && AUTH_HEADER.equals(old.getAuthType()) && StringUtils.hasText(old.getAuthEnc())) {
            try {
                for (ToolHeader h : parseStoredHeaders(decrypt(old.getAuthEnc()))) {
                    if (StringUtils.hasText(h.getName())) {
                        oldValues.put(h.getName().trim().toLowerCase(Locale.ROOT), h.getValue() == null ? "" : h.getValue());
                    }
                }
            } catch (Exception ignore) {
                // 旧密文无法解密时视为无可复用值
            }
        }
        List<Map<String, String>> headers = new ArrayList<>();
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
                if (RESERVED_HEADERS.contains(hn.toLowerCase(Locale.ROOT))) {
                    throw new BizException("请求头「" + hn + "」由系统保留，不能自定义");
                }
                if (hv.contains("\r") || hv.contains("\n")) {
                    throw new BizException("请求头「" + hn + "」的值不能包含换行");
                }
                if (hv.length() > 2000) {
                    throw new BizException("请求头「" + hn + "」的值过长");
                }
                if (hv.isEmpty()) {
                    hv = oldValues.getOrDefault(hn.toLowerCase(Locale.ROOT), "");
                }
                Map<String, String> m = new LinkedHashMap<>();
                m.put("name", hn);
                m.put("value", hv);
                headers.add(m);
            }
        }
        if (headers.isEmpty()) {
            throw new BizException("自定义请求头认证至少需要填写一个请求头");
        }
        String json;
        try {
            json = om.writeValueAsString(headers);
        } catch (Exception e) {
            throw new BizException("请求头序列化失败");
        }
        return ENC_PREFIX + enc(json);
    }

    private String enc(String plain) {
        try {
            return dsCrypto.encrypt(plain);
        } catch (Exception e) {
            throw new BizException("认证信息加密失败，请检查加密密钥配置");
        }
    }

    private String decrypt(String enc) {
        if (!StringUtils.hasText(enc)) {
            return "";
        }
        String raw = enc.startsWith(ENC_PREFIX) ? enc.substring(ENC_PREFIX.length()) : enc;
        return dsCrypto.decrypt(raw);
    }

    private List<ToolHeader> parseStoredHeaders(String plain) {
        if (!StringUtils.hasText(plain)) {
            return List.of();
        }
        try {
            List<ToolHeader> list = om.readValue(plain, new TypeReference<List<ToolHeader>>() {});
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private void applyMcpFields(ToolDef t, McpServer s, McpClient.ToolInfo ti, String schemaJson) {
        String title = StringUtils.hasText(ti.title) ? ti.title.trim() : ti.name;
        if (title.length() > 64) {
            title = title.substring(0, 64);
        }
        String desc = ti.description == null ? "" : ti.description.trim();
        if (desc.isEmpty()) {
            desc = "MCP 服务「" + s.getName() + "」提供的工具：" + ti.name;
        }
        if (desc.length() > 500) {
            desc = desc.substring(0, 500);
        }
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("serverId", s.getId());
        cfg.put("remoteName", ti.name);
        if (StringUtils.hasText(schemaJson)) {
            try {
                cfg.put("inputSchema", om.readValue(schemaJson, new TypeReference<LinkedHashMap<String, Object>>() {}));
            } catch (Exception ignore) {
                // schema 解析失败仅保留参数列表
            }
        }
        t.setType(TYPE_MCP);
        t.setOrgId(s.getOrgId());
        t.setName(title);
        t.setDescription(desc);
        t.setServerId(s.getId());
        t.setRemoteName(ti.name);
        t.setParamsJson(buildParamsJson(ti.inputSchema));
        t.setConfigJson(writeJson(cfg));
    }

    /** 推导给模型 / 页面使用的参数列表（integer / number / boolean 保留，数组与对象按 JSON 字符串传入） */
    private String buildParamsJson(JsonNode schema) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (schema != null && schema.isObject()) {
            Set<String> required = new HashSet<>();
            JsonNode req = schema.get("required");
            if (req != null && req.isArray()) {
                for (JsonNode r : req) {
                    required.add(r.asText());
                }
            }
            JsonNode props = schema.get("properties");
            if (props != null && props.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> it = props.fields();
                while (it.hasNext() && out.size() < MAX_PARAMS) {
                    Map.Entry<String, JsonNode> en = it.next();
                    JsonNode ps = en.getValue();
                    String ptype = "string";
                    String hint = "";
                    if (ps != null && ps.isObject()) {
                        String raw = jsonType(ps.get("type"));
                        if ("integer".equals(raw) || "number".equals(raw) || "boolean".equals(raw)) {
                            ptype = raw;
                        } else if ("array".equals(raw)) {
                            hint = "（JSON 数组，按 JSON 字符串传入）";
                        } else if ("object".equals(raw)) {
                            hint = "（JSON 对象，按 JSON 字符串传入）";
                        }
                    }
                    String desc = ps != null && ps.isObject() && ps.hasNonNull("description")
                            ? ps.get("description").asText().trim() : "";
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("name", en.getKey());
                    p.put("type", ptype);
                    p.put("description", limit(desc, 150) + hint);
                    p.put("required", required.contains(en.getKey()));
                    out.add(p);
                }
            }
        }
        return writeJson(out);
    }

    private String jsonType(JsonNode ty) {
        if (ty == null || ty.isNull()) {
            return "";
        }
        if (ty.isTextual()) {
            return ty.asText();
        }
        if (ty.isArray()) {
            for (JsonNode t : ty) {
                if (t.isTextual() && !"null".equals(t.asText())) {
                    return t.asText();
                }
            }
        }
        return "";
    }

    private String schemaJson(JsonNode schema) {
        if (schema == null || schema.isNull()) {
            return null;
        }
        try {
            String s = om.writeValueAsString(schema);
            return s.length() > 60000 ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    /** 远程工具名 → 合法工具编码（字母开头、字母数字下划线、2~40 位、全局唯一） */
    private String genCode(String remoteName, Long selfId) {
        String base = remoteName == null ? "" : remoteName.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_]+", "_").replaceAll("_+", "_").replaceAll("^_+|_+$", "");
        if (base.isEmpty()) {
            base = "tool";
        }
        if (!Character.isLetter(base.charAt(0))) {
            base = "t_" + base;
        }
        if (base.length() > 32) {
            base = base.substring(0, 32);
        }
        if (base.length() < 2) {
            base = base + "_tool";
        }
        String code = base;
        int seq = 2;
        while (true) {
            ToolDef same = toolMapper.getByCode(code);
            if (same == null || Objects.equals(same.getId(), selfId)) {
                return code;
            }
            String suffix = "_" + seq++;
            code = base.substring(0, Math.min(base.length(), 40 - suffix.length())) + suffix;
        }
    }

    public McpServerVO toVO(McpServer s) {
        McpServerVO vo = new McpServerVO();
        vo.setId(s.getId());
        vo.setOrgId(s.getOrgId());
        if (s.getOrgId() != null && s.getOrgId() != 0) {
            SysOrg org = orgMapper.get(s.getOrgId());
            if (org != null) {
                vo.setOrgName(org.getName());
            }
        } else {
            vo.setOrgName("全局");
        }
        vo.setName(s.getName());
        vo.setTransport(StringUtils.hasText(s.getTransport()) ? s.getTransport() : McpClient.TRANSPORT_HTTP);
        vo.setEndpoint(s.getEndpoint());
        vo.setAuthType(StringUtils.hasText(s.getAuthType()) ? s.getAuthType() : AUTH_NONE);
        String type = vo.getAuthType();
        boolean has = StringUtils.hasText(s.getAuthEnc());
        vo.setHasToken(has);
        List<ToolHeader> safe = new ArrayList<>();
        if (AUTH_HEADER.equals(type) && has) {
            try {
                for (ToolHeader h : parseStoredHeaders(decrypt(s.getAuthEnc()))) {
                    if (h == null) {
                        continue;
                    }
                    ToolHeader vh = new ToolHeader();
                    vh.setName(h.getName());
                    boolean hv = h.getValue() != null && !h.getValue().isEmpty();
                    vh.setValue("");
                    vh.setHasValue(hv);
                    vh.setMaskedValue(hv ? MASKED_VALUE : "");
                    safe.add(vh);
                }
            } catch (Exception ignore) {
                // 密文无法解密时仅展示空列表，编辑时需重填
            }
        }
        vo.setHeaders(safe);
        vo.setStatus(s.getStatus());
        vo.setLastSyncAt(s.getLastSyncAt());
        vo.setLastError(s.getLastError());
        vo.setToolCount(toolMapper.countByServer(s.getId()));
        vo.setCreatedAt(s.getCreatedAt());
        vo.setUpdatedAt(s.getUpdatedAt());
        return vo;
    }

    public McpServer requireVisible(Long id) {
        LoginUser cur = UserContext.require();
        if (id == null) {
            throw new BizException("请先选择 MCP 服务");
        }
        McpServer s = serverMapper.get(id);
        if (s == null) {
            throw new BizException("MCP 服务不存在");
        }
        if (!canSee(s, cur, visibleOrgIds(cur))) {
            throw new BizException("无权访问该 MCP 服务");
        }
        return s;
    }

    private boolean canSee(McpServer s, LoginUser cur, Set<Long> visible) {
        if (s.getOrgId() != null && s.getOrgId() == 0) {
            return true;
        }
        return visible == null || visible.contains(s.getOrgId()) || Objects.equals(cur.getUserId(), s.getCreatedBy());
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

    private List<Long> parseIds(String json) {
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
            throw new BizException("序列化失败");
        }
    }

    private String errMsg(Throwable e) {
        if (e.getMessage() != null && !e.getMessage().isBlank()) {
            return e.getMessage();
        }
        return e.getClass().getSimpleName();
    }

    private String limit(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
