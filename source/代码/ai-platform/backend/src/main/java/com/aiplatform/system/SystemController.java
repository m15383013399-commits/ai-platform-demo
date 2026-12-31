package com.aiplatform.system;

import com.aiplatform.agent.mapper.AgentMapper;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.eval.mapper.EvalMapper;
import com.aiplatform.feedback.mapper.FeedbackMapper;
import com.aiplatform.knowledge.mapper.KbBaseMapper;
import com.aiplatform.knowledge.mapper.KbChunkMapper;
import com.aiplatform.knowledge.mapper.KbDocumentMapper;
import com.aiplatform.mcp.mapper.McpServerMapper;
import com.aiplatform.ontology.mapper.*;
import com.aiplatform.ontology.service.GraphStore;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.entity.SysPermission;
import com.aiplatform.system.mapper.SysPermissionMapper;
import com.aiplatform.system.mapper.SysRoleMapper;
import com.aiplatform.system.mapper.SysUserMapper;
import com.aiplatform.system.service.SysOrgService;
import com.aiplatform.tool.mapper.ToolDefMapper;
import com.aiplatform.workflow.mapper.WorkflowDefMapper;
import com.aiplatform.workflow.mapper.WorkflowRunMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemController {

    private final DomainMapper domainMapper;
    private final ObjectTypeMapper objectTypeMapper;
    private final RelationTypeMapper relationTypeMapper;
    private final OntInstanceMapper instanceMapper;
    private final OntEdgeMapper edgeMapper;
    private final GraphStore graphStore;
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redis;
    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final SysOrgService sysOrgService;
    private final KbBaseMapper kbBaseMapper;
    private final KbDocumentMapper kbDocumentMapper;
    private final KbChunkMapper kbChunkMapper;
    private final AgentMapper agentMapper;
    private final ToolDefMapper toolDefMapper;
    private final McpServerMapper mcpServerMapper;
    private final WorkflowDefMapper workflowDefMapper;
    private final WorkflowRunMapper workflowRunMapper;
    private final EvalMapper evalMapper;
    private final FeedbackMapper feedbackMapper;

    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("domains", domainMapper.countAll());
        data.put("objectTypes", objectTypeMapper.countAll());
        data.put("relationTypes", relationTypeMapper.countAll());
        data.put("instances", instanceMapper.countAll());
        data.put("edges", edgeMapper.countAll());
        data.put("users", sysUserMapper.countAll());
        data.put("roles", sysRoleMapper.countAll());
        data.put("orgs", sysOrgService.listAll().size());
        data.put("kbs", kbBaseMapper.countAll());
        data.put("kbDocuments", kbDocumentMapper.countAll());
        data.put("kbChunks", kbChunkMapper.countAll());
        data.put("agents", agentMapper.countAll());
        data.put("tools", toolDefMapper.countAll());
        data.put("mcpServers", mcpServerMapper.countAll());
        data.put("workflows", workflowDefMapper.countAll());
        data.put("workflowRuns", workflowRunMapper.countAll());
        data.put("evalDatasets", evalMapper.countDatasets());
        data.put("evalRuns", evalMapper.countRuns());
        Map<String, Object> fb = feedbackMapper.countAll(null);
        data.put("feedbackUp", intOf(fb == null ? null : fb.get("up")));
        data.put("feedbackDown", intOf(fb == null ? null : fb.get("down")));
        data.put("infra", health());
        return ApiResponse.ok(data);
    }

    private static int intOf(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> healthApi() {
        return ApiResponse.ok(health());
    }

    /** 组织树（任何登录用户可用：用户管理页的组织筛选/选择需要） */
    @GetMapping("/org-tree")
    public ApiResponse<List<SysOrg>> orgTree() {
        return ApiResponse.ok(sysOrgService.tree());
    }

    /** 全部权限点（角色授权页需要） */
    @GetMapping("/permissions")
    public ApiResponse<List<SysPermission>> permissions() {
        return ApiResponse.ok(sysPermissionMapper.listAll());
    }

    private Map<String, Object> health() {
        Map<String, Object> infra = new LinkedHashMap<>();
        infra.put("mysql", pingMysql());
        infra.put("neo4j", graphStore.ping());
        infra.put("redis", pingRedis());
        return infra;
    }

    private boolean pingMysql() {
        try {
            Integer v = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return v != null && v == 1;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean pingRedis() {
        try {
            String pong = redis.execute((RedisCallback<String>) conn -> conn.ping());
            return "PONG".equalsIgnoreCase(pong);
        } catch (Exception e) {
            return false;
        }
    }
}
