package com.aiplatform.system;

import com.aiplatform.agent.entity.Agent;
import com.aiplatform.agent.mapper.AgentMapper;
import com.aiplatform.agent.service.AgentService;
import com.aiplatform.ai.entity.AiModel;
import com.aiplatform.ai.mapper.AiModelMapper;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.eval.entity.EvalCase;
import com.aiplatform.eval.entity.EvalDataset;
import com.aiplatform.eval.mapper.EvalMapper;
import com.aiplatform.knowledge.config.AiProperties;
import com.aiplatform.knowledge.entity.KbBase;
import com.aiplatform.knowledge.entity.KbChunk;
import com.aiplatform.knowledge.mapper.KbBaseMapper;
import com.aiplatform.knowledge.mapper.KbChunkMapper;
import com.aiplatform.knowledge.service.KbService;
import com.aiplatform.mcp.dto.McpServerReq;
import com.aiplatform.mcp.dto.McpServerVO;
import com.aiplatform.mcp.mapper.McpServerMapper;
import com.aiplatform.mcp.service.McpServerService;
import com.aiplatform.ontology.dto.EdgeReq;
import com.aiplatform.ontology.dto.InstanceReq;
import com.aiplatform.ontology.dto.SyncResultVO;
import com.aiplatform.ontology.entity.Domain;
import com.aiplatform.ontology.entity.ObjectType;
import com.aiplatform.ontology.entity.OntDatasource;
import com.aiplatform.ontology.entity.OntEdge;
import com.aiplatform.ontology.entity.OntInstance;
import com.aiplatform.ontology.entity.OntMapping;
import com.aiplatform.ontology.entity.RelationType;
import com.aiplatform.ontology.entity.ReviewRule;
import com.aiplatform.ontology.mapper.DomainMapper;
import com.aiplatform.ontology.mapper.ObjectTypeMapper;
import com.aiplatform.ontology.mapper.OntDatasourceMapper;
import com.aiplatform.ontology.mapper.OntEdgeMapper;
import com.aiplatform.ontology.mapper.OntInstanceMapper;
import com.aiplatform.ontology.mapper.OntMappingMapper;
import com.aiplatform.ontology.mapper.OntSyncLogMapper;
import com.aiplatform.ontology.mapper.RelationTypeMapper;
import com.aiplatform.ontology.mapper.ReviewRuleMapper;
import com.aiplatform.ontology.service.DsCrypto;
import com.aiplatform.ontology.service.GraphStore;
import com.aiplatform.ontology.service.OntologyMappingService;
import com.aiplatform.ontology.service.OntologyService;
import com.aiplatform.ontology.service.ReviewRuleService;
import com.aiplatform.prompt.entity.PromptTemplate;
import com.aiplatform.prompt.entity.PromptVersion;
import com.aiplatform.prompt.mapper.PromptMapper;
import com.aiplatform.prompt.mapper.PromptVersionMapper;
import com.aiplatform.tool.entity.ToolDef;
import com.aiplatform.tool.mapper.ToolDefMapper;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.entity.SysPermission;
import com.aiplatform.system.entity.SysRole;
import com.aiplatform.system.entity.SysUser;
import com.aiplatform.system.mapper.SysOrgMapper;
import com.aiplatform.system.mapper.SysPermissionMapper;
import com.aiplatform.system.mapper.SysRoleMapper;
import com.aiplatform.system.mapper.SysUserMapper;
import com.aiplatform.tool.service.ToolService;
import com.aiplatform.workflow.entity.WorkflowDef;
import com.aiplatform.workflow.mapper.WorkflowDefMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 首次启动时写入演示数据：
 * 1. 演示本体「企业风险管理」（组织 / 风险点 / 控制措施 / 制度）
 * 2. RBAC 基础数据：组织树、权限点、角色、演示账号
 * 对应数据已存在则跳过。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

    private final DomainMapper domainMapper;
    private final OntologyService service;
    private final SysOrgMapper sysOrgMapper;
    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final KbBaseMapper kbBaseMapper;
    private final KbService kbService;
    private final AiModelMapper aiModelMapper;
    private final AiProperties aiProperties;
    private final AgentMapper agentMapper;
    private final ToolDefMapper toolDefMapper;
    private final OntologyMappingService ontologyMappingService;
    private final OntDatasourceMapper ontDatasourceMapper;
    private final OntMappingMapper ontMappingMapper;
    private final OntInstanceMapper ontInstanceMapper;
    private final OntEdgeMapper ontEdgeMapper;
    private final OntSyncLogMapper ontSyncLogMapper;
    private final ObjectTypeMapper objectTypeMapper;
    private final RelationTypeMapper relationTypeMapper;
    private final ReviewRuleMapper reviewRuleMapper;
    private final ReviewRuleService reviewRuleService;
    private final WorkflowDefMapper workflowDefMapper;
    private final PromptMapper promptMapper;
    private final PromptVersionMapper promptVersionMapper;
    private final EvalMapper evalMapper;
    private final KbChunkMapper kbChunkMapper;
    private final McpServerMapper mcpServerMapper;
    private final McpServerService mcpServerService;
    private final GraphStore graphStore;
    private final DsCrypto dsCrypto;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;

    @Value("${spring.datasource.url}")
    private String platformJdbcUrl;
    @Value("${spring.datasource.username}")
    private String platformDbUser;
    @Value("${spring.datasource.password:}")
    private String platformDbPassword;
    @Value("${app.contract-demo.jdbc-url:}")
    private String contractJdbcUrlOverride;
    /** 当前后端监听端口（演示 HTTP 工具「平台健康检查」调用本机 /api/system/health） */
    @Value("${server.port:8080}")
    private String serverPort;
    /** 演示 MCP 服务端点（为空则不自动写入 MCP 演示数据；需先部署 mcp-demo 服务并配置出网白名单） */
    @Value("${app.mcp.demo-endpoint:}")
    private String mcpDemoEndpoint;

    @Override
    public void run(String... args) {
        try {
            ensureAgentMultiDomainColumn();
        } catch (Exception e) {
            log.warn("agent multi-domain migration skipped: {}", e.getMessage());
        }
        try {
            ensureAgentWorkflowColumn();
        } catch (Exception e) {
            log.warn("agent workflow column migration skipped: {}", e.getMessage());
        }
        try {
            ensureKbEmbeddingColumns();
        } catch (Exception e) {
            log.warn("kb embedding columns migration skipped: {}", e.getMessage());
        }
        try {
            ensureKbStorageColumns();
        } catch (Exception e) {
            log.warn("kb storage columns migration skipped: {}", e.getMessage());
        }
        try {
            ensureReviewRuleTable();
            ensureReviewRuleExtendedColumns();
        } catch (Exception e) {
            log.warn("review_rule table ensure skipped: {}", e.getMessage());
        }
        try {
            ensureOntologyNamespaceColumns();
        } catch (Exception e) {
            log.warn("ontology namespace columns ensure skipped: {}", e.getMessage());
        }
        try {
            ensureOntologyVersionTable();
        } catch (Exception e) {
            log.warn("ontology version table ensure skipped: {}", e.getMessage());
        }
        try {
            if (domainMapper.countAll() == 0) {
                initDemo();
                log.info("demo ontology initialized");
            } else {
                // 自愈：演示域已存在但实例为空（例如首次初始化时 Neo4j 尚未就绪导致实例事务回滚）时补种演示实例与关系
                ensureRiskDemoInstances();
            }
        } catch (Exception e) {
            log.warn("demo ontology init skipped: {}", e.getMessage());
        }
        try {
            if (sysUserMapper.countAll() == 0) {
                initRbac();
                log.info("rbac data initialized");
            }
        } catch (Exception e) {
            log.warn("rbac init skipped: {}", e.getMessage());
        }
        try {
            ensureKnowledgePerm();
        } catch (Exception e) {
            log.warn("knowledge perm ensure skipped: {}", e.getMessage());
        }
        try {
            if (kbBaseMapper.countAll() == 0) {
                initKbDemo();
                log.info("knowledge demo initialized");
            }
        } catch (Exception e) {
            log.warn("knowledge demo init skipped: {}", e.getMessage());
        }
        try {
            ensureAiConfig();
        } catch (Exception e) {
            log.warn("ai config init skipped: {}", e.getMessage());
        }
        try {
            ensureAgentPerm();
        } catch (Exception e) {
            log.warn("agent perm ensure skipped: {}", e.getMessage());
        }
        try {
            if (agentMapper.countAll() == 0) {
                initAgentDemo();
                log.info("agent demo initialized");
            }
        } catch (Exception e) {
            log.warn("agent demo init skipped: {}", e.getMessage());
        }
        try {
            ensureToolPerm();
        } catch (Exception e) {
            log.warn("tool perm ensure skipped: {}", e.getMessage());
        }
        try {
            ensureMcpTables();
        } catch (Exception e) {
            log.warn("mcp tables ensure skipped: {}", e.getMessage());
        }
        try {
            ensureMcpPerm();
        } catch (Exception e) {
            log.warn("mcp perm ensure skipped: {}", e.getMessage());
        }
        try {
            ensureToolSeed();
        } catch (Exception e) {
            log.warn("tool seed skipped: {}", e.getMessage());
        }
        try {
            ensureWorkflowTables();
        } catch (Exception e) {
            log.warn("workflow tables ensure skipped: {}", e.getMessage());
        }
        try {
            ensureWorkflowPerm();
        } catch (Exception e) {
            log.warn("workflow perm ensure skipped: {}", e.getMessage());
        }
        try {
            ensureWorkflowDemo();
        } catch (Exception e) {
            log.warn("workflow demo skipped: {}", e.getMessage());
        }
        try {
            ensureObserveEvalTables();
        } catch (Exception e) {
            log.warn("observe/eval tables ensure skipped: {}", e.getMessage());
        }
        try {
            ensureObserveEvalPerm();
        } catch (Exception e) {
            log.warn("observe/eval perm ensure skipped: {}", e.getMessage());
        }
        try {
            ensureEvalJudgeFeedback();
        } catch (Exception e) {
            log.warn("eval judge/feedback ensure skipped: {}", e.getMessage());
        }
        try {
            ensureConversationSummaryColumns();
        } catch (Exception e) {
            log.warn("conversation summary columns ensure skipped: {}", e.getMessage());
        }
        try {
            ensureOntologyChangeTable();
        } catch (Exception e) {
            log.warn("ontology change table ensure skipped: {}", e.getMessage());
        }
        try {
            ensureOntologyChangePerm();
        } catch (Exception e) {
            log.warn("ontology change perm ensure skipped: {}", e.getMessage());
        }
        try {
            ensurePromptTables();
        } catch (Exception e) {
            log.warn("prompt tables ensure skipped: {}", e.getMessage());
        }
        try {
            ensurePromptPerm();
        } catch (Exception e) {
            log.warn("prompt perm ensure skipped: {}", e.getMessage());
        }
        try {
            ensurePromptSeed();
        } catch (Exception e) {
            log.warn("prompt seed skipped: {}", e.getMessage());
        }
        try {
            ensureContractDemo();
        } catch (Exception e) {
            log.warn("contract demo skipped: {}", e.getMessage());
        }
        try {
            ensureToolDemo();
        } catch (Exception e) {
            log.warn("tool demo skipped: {}", e.getMessage());
        }
        try {
            ensureMcpDemo();
        } catch (Exception e) {
            log.warn("mcp demo skipped: {}", e.getMessage());
        }
        try {
            ensureEvalDemo();
        } catch (Exception e) {
            log.warn("eval demo skipped: {}", e.getMessage());
        }
    }

    /** 运行追踪 + 评测表（幂等，等价于 sql/17_observe_eval.sql） */
    private void ensureObserveEvalTables() {
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS trace_run (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "trace_id VARCHAR(48) NOT NULL," +
                "scene VARCHAR(24) NOT NULL," +
                "ref_id BIGINT NULL," +
                "ref_name VARCHAR(128) NULL," +
                "question TEXT NULL," +
                "answer_preview TEXT NULL," +
                "status VARCHAR(16) NOT NULL DEFAULT 'OK'," +
                "error_msg VARCHAR(1000) NULL," +
                "duration_ms INT NOT NULL DEFAULT 0," +
                "prompt_tokens INT NOT NULL DEFAULT 0," +
                "completion_tokens INT NOT NULL DEFAULT 0," +
                "span_count INT NOT NULL DEFAULT 0," +
                "user_id BIGINT NULL," +
                "username VARCHAR(64) NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id), UNIQUE KEY uk_trace_run_id (trace_id)," +
                "KEY idx_trace_scene_time (scene, created_at), KEY idx_trace_user (user_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='运行追踪：一次请求一条'");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS trace_span (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "trace_id VARCHAR(48) NOT NULL," +
                "span_id VARCHAR(48) NOT NULL," +
                "parent_span VARCHAR(48) NULL," +
                "kind VARCHAR(24) NOT NULL," +
                "name VARCHAR(128) NOT NULL," +
                "status VARCHAR(16) NOT NULL DEFAULT 'OK'," +
                "start_ms INT NOT NULL DEFAULT 0," +
                "duration_ms INT NOT NULL DEFAULT 0," +
                "detail_json TEXT NULL," +
                "error_msg VARCHAR(500) NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id), UNIQUE KEY uk_trace_span (trace_id, span_id), KEY idx_span_trace (trace_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='运行追踪：阶段 span'");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS eval_dataset (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "name VARCHAR(128) NOT NULL," +
                "scene VARCHAR(16) NOT NULL," +
                "kb_id BIGINT NULL," +
                "agent_id BIGINT NULL," +
                "top_k INT NOT NULL DEFAULT 4," +
                "description VARCHAR(500) NULL," +
                "status TINYINT NOT NULL DEFAULT 1," +
                "created_by BIGINT NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id), KEY idx_eval_ds_creator (created_by)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评测集'");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS eval_case (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "dataset_id BIGINT NOT NULL," +
                "question VARCHAR(2000) NOT NULL," +
                "expected_answer TEXT NULL," +
                "keywords VARCHAR(1000) NULL," +
                "expected_chunk_ids VARCHAR(500) NULL," +
                "sort INT NOT NULL DEFAULT 0," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id), KEY idx_eval_case_ds (dataset_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评测用例'");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS eval_run (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "dataset_id BIGINT NOT NULL," +
                "dataset_name VARCHAR(128) NOT NULL," +
                "scene VARCHAR(16) NOT NULL," +
                "status VARCHAR(16) NOT NULL DEFAULT 'RUNNING'," +
                "total_cases INT NOT NULL DEFAULT 0," +
                "success_cases INT NOT NULL DEFAULT 0," +
                "avg_keyword_coverage DECIMAL(6,4) NULL," +
                "citation_valid_rate DECIMAL(6,4) NULL," +
                "recall_at_k DECIMAL(6,4) NULL," +
                "no_answer_rate DECIMAL(6,4) NULL," +
                "avg_duration_ms INT NULL," +
                "p95_duration_ms INT NULL," +
                "avg_prompt_tokens INT NULL," +
                "avg_completion_tokens INT NULL," +
                "error_msg VARCHAR(1000) NULL," +
                "user_id BIGINT NULL," +
                "username VARCHAR(64) NULL," +
                "started_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "finished_at DATETIME NULL," +
                "PRIMARY KEY (id), KEY idx_eval_run_ds (dataset_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评测运行记录（汇总指标）'");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS eval_result (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "run_id BIGINT NOT NULL," +
                "case_id BIGINT NOT NULL," +
                "question VARCHAR(2000) NOT NULL," +
                "answer MEDIUMTEXT NULL," +
                "expected_answer TEXT NULL," +
                "model VARCHAR(128) NULL," +
                "status VARCHAR(16) NOT NULL DEFAULT 'OK'," +
                "error_msg VARCHAR(500) NULL," +
                "keyword_coverage DECIMAL(6,4) NULL," +
                "keywords_hit VARCHAR(500) NULL," +
                "citation_valid TINYINT NULL," +
                "recall_at_k DECIMAL(6,4) NULL," +
                "hit_chunk_ids VARCHAR(500) NULL," +
                "duration_ms INT NOT NULL DEFAULT 0," +
                "prompt_tokens INT NOT NULL DEFAULT 0," +
                "completion_tokens INT NOT NULL DEFAULT 0," +
                "trace_id VARCHAR(48) NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id), KEY idx_eval_result_run (run_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评测运行结果明细'");
    }

    /** P2 评测补齐：eval_result/eval_run 增量列 + ai_feedback 表（幂等，等价于 sql/25_eval_judge_feedback.sql） */
    private void ensureEvalJudgeFeedback() {
        addColumnIfMissing("eval_result", "judge_score",
                "DECIMAL(6,4) NULL COMMENT 'LLM-as-judge 评分 0~1' AFTER completion_tokens");
        addColumnIfMissing("eval_result", "judge_reason",
                "VARCHAR(1000) NULL COMMENT 'LLM 评审理由' AFTER judge_score");
        addColumnIfMissing("eval_result", "judge_model",
                "VARCHAR(128) NULL COMMENT '评审所用模型配置名' AFTER judge_reason");
        addColumnIfMissing("eval_result", "human_score",
                "TINYINT NULL COMMENT '人工标注：1 赞 / 0 中 / -1 踩' AFTER judge_model");
        addColumnIfMissing("eval_result", "human_comment",
                "VARCHAR(500) NULL COMMENT '人工标注备注' AFTER human_score");
        addColumnIfMissing("eval_run", "avg_judge_score",
                "DECIMAL(6,4) NULL COMMENT 'LLM 评审分均值 0~1' AFTER avg_completion_tokens");
        addColumnIfMissing("eval_run", "judge_count",
                "INT NOT NULL DEFAULT 0 COMMENT '成功评审的用例数' AFTER avg_judge_score");
        addColumnIfMissing("eval_run", "human_reviewed",
                "INT NOT NULL DEFAULT 0 COMMENT '已人工标注的用例数' AFTER judge_count");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS ai_feedback (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "biz_type VARCHAR(16) NOT NULL COMMENT '业务类型：QA / AGENT'," +
                "ref_id VARCHAR(64) NOT NULL COMMENT '回答唯一标识（traceId）'," +
                "user_id BIGINT NOT NULL," +
                "username VARCHAR(64) NULL," +
                "score TINYINT NOT NULL COMMENT '1 点赞 / -1 点踩 / 0 撤销'," +
                "comment VARCHAR(500) NULL," +
                "question VARCHAR(1000) NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id), UNIQUE KEY uk_feedback_user (biz_type, ref_id, user_id), " +
                "KEY idx_feedback_ref (biz_type, ref_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='线上回答反馈：点赞点踩 + 备注'");
    }

    /** P3 会话摘要：agent_conversation 增加摘要列（幂等） */
    private void ensureConversationSummaryColumns() {
        addColumnIfMissing("agent_conversation", "summary",
                "MEDIUMTEXT NULL COMMENT '长对话压缩摘要（较早消息）' AFTER title");
        addColumnIfMissing("agent_conversation", "summary_msg_count",
                "INT NOT NULL DEFAULT 0 COMMENT '生成摘要时已覆盖的消息数' AFTER summary");
    }

    /** P4 提示词管理 + Skill 打包：ai_prompt / ai_prompt_version 建表（幂等，等价于 sql/27_p4_prompt_skill.sql） */
    private void ensurePromptTables() {
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS ai_prompt (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "org_id BIGINT NOT NULL DEFAULT 0 COMMENT '所属组织（0 表示全局）'," +
                "code VARCHAR(64) NOT NULL COMMENT '提示词编码（唯一）'," +
                "name VARCHAR(64) NOT NULL COMMENT '提示词名称'," +
                "scene VARCHAR(16) NOT NULL DEFAULT 'AGENT' COMMENT '场景：AGENT / QA / WORKFLOW / JUDGE / OTHER'," +
                "description VARCHAR(255) NULL COMMENT '说明'," +
                "content TEXT NOT NULL COMMENT '提示词内容，支持 {{变量}}'," +
                "version INT NOT NULL DEFAULT 1 COMMENT '当前版本号'," +
                "status TINYINT NOT NULL DEFAULT 1 COMMENT '1启用 0停用'," +
                "created_by BIGINT NULL," +
                "updated_by BIGINT NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id)," +
                "UNIQUE KEY uk_ai_prompt_code (code)," +
                "KEY idx_ai_prompt_scene (scene)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='提示词模板'");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS ai_prompt_version (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "prompt_id BIGINT NOT NULL COMMENT '提示词模板 id'," +
                "version INT NOT NULL COMMENT '版本号（从 1 开始）'," +
                "content TEXT NOT NULL COMMENT '该版本内容快照'," +
                "change_note VARCHAR(255) NULL COMMENT '变更说明'," +
                "created_by BIGINT NULL," +
                "created_by_name VARCHAR(64) NULL COMMENT '操作人姓名'," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id)," +
                "UNIQUE KEY uk_ai_prompt_version (prompt_id, version)," +
                "KEY idx_ai_prompt_version_prompt (prompt_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='提示词版本快照'");
    }

    /** P4：prompt:view / prompt:edit 权限点，授 ADMIN / MODELER / ORG_ADMIN（幂等） */
    private void ensurePromptPerm() {
        SysPermission view = sysPermissionMapper.getByCode("prompt:view");
        if (view == null) {
            view = new SysPermission();
            view.setCode("prompt:view");
            view.setName("提示词");
            view.setModule("提示词");
            view.setType("MENU");
            view.setSort(60);
            sysPermissionMapper.insert(view);
            log.info("prompt:view permission ensured");
        }
        SysPermission edit = sysPermissionMapper.getByCode("prompt:edit");
        if (edit == null) {
            edit = new SysPermission();
            edit.setCode("prompt:edit");
            edit.setName("提示词编辑");
            edit.setModule("提示词");
            edit.setType("BUTTON");
            edit.setSort(61);
            sysPermissionMapper.insert(edit);
            log.info("prompt:edit permission ensured");
        }
        grantRolePerms(view, "ADMIN", "MODELER", "ORG_ADMIN");
        grantRolePerms(edit, "ADMIN", "MODELER", "ORG_ADMIN");
    }

    /** P4：首次启动（ai_prompt 为空）写入跨场景演示提示词模板（含 {{变量}} 与版本 1 快照） */
    private void ensurePromptSeed() {
        if (promptMapper.countAll() > 0) {
            return;
        }
        SysUser admin = sysUserMapper.getByUsername("admin");
        Long adminId = admin == null ? null : admin.getId();
        seedPrompt(adminId, "risk-qa-assistant", "风险制度问答助手", "AGENT",
                "依据制度库与本体数据回答风险与制度问题，按编号引用",
                "你是「{{agentName}}」，一名企业风险与制度管理助手，熟悉全面风险管理、内部控制与制度流程。\n"
                        + "1. 优先依据【参考资料】与【本体知识】回答，引用资料时用 [n] 标注来源；\n"
                        + "2. 涉及制度条款、风险等级、审批流程时，说明依据的制度名称与条款要点；\n"
                        + "3. 资料未覆盖或内容冲突时明确说明，不编造条款或数据；\n"
                        + "4. 使用简体中文，先给结论，再分点说明依据与建议。");
        seedPrompt(adminId, "contract-review-assistant", "合同审查助手", "AGENT",
                "识别合同风险条款，按「风险条款 → 依据 → 影响 → 建议」输出",
                "你是一名合同审查助手，负责识别合同条款风险并给出可执行的修改建议。\n"
                        + "1. 依据【参考资料】中的合同管理制度与【本体知识】中的合同、相对方、制度关系开展审查；\n"
                        + "2. 按「风险条款 → 依据 / 违反的制度 → 风险影响 → 修改建议」的结构输出；\n"
                        + "3. 涉及金额、期限、违约责任等关键条款时引用原文，并用 [n] 标注来源；\n"
                        + "4. 未在资料中找到依据的推断标注「待人工确认」，不虚构制度条款。");
        seedPrompt(adminId, "kb-qa-cite", "知识库问答（引用标注）", "QA",
                "知识库检索问答模板，强制基于参考资料并按 [n] 标注引用",
                "你是「{{kbNames}}」的问答助手。\n"
                        + "请仅依据提供的【参考资料】回答用户问题；资料不足时回答「现有资料未覆盖该问题」，不要补充资料之外的内容。\n"
                        + "回答时用 [1][2] 标注引用片段编号，分点作答，使用简体中文。");
        seedPrompt(adminId, "eval-judge-rubric", "评测评分细则", "JUDGE",
                "LLM 评委打分模板：对比参考答案输出 score / reason JSON",
                "你是严谨的评测评委。请对比参考答案，对实际回答的准确性、完整性与相关性打分（0~10 分）。\n"
                        + "【问题】{{question}}\n"
                        + "【参考答案】{{expectedAnswer}}\n"
                        + "【实际回答】{{answer}}\n"
                        + "仅输出 JSON：{\"score\": 0~10 的数字, \"reason\": \"50 字以内的评分理由\"}");
        seedPrompt(adminId, "workflow-approval-brief", "流程审批摘要", "WORKFLOW",
                "工作流节点输出汇总为审批人可读的简洁摘要",
                "你是流程审批助手，请根据 {{workflowName}} 的输入与节点输出生成简洁的审批摘要：\n"
                        + "1. 先给结论与关键数据；\n"
                        + "2. 列出需要审批人重点关注的风险点或异常；\n"
                        + "3. 不超过 200 字，使用简体中文。");
        log.info("prompt demo templates seeded: 5");
    }

    private void seedPrompt(Long adminId, String code, String name, String scene, String description, String content) {
        PromptTemplate p = new PromptTemplate();
        p.setOrgId(0L);
        p.setCode(code);
        p.setName(name);
        p.setScene(scene);
        p.setDescription(description);
        p.setContent(content);
        p.setVersion(1);
        p.setStatus(1);
        p.setCreatedBy(adminId);
        p.setUpdatedBy(adminId);
        promptMapper.insert(p);
        PromptVersion v = new PromptVersion();
        v.setPromptId(p.getId());
        v.setVersion(1);
        v.setContent(content);
        v.setChangeNote("初始版本");
        v.setCreatedBy(adminId);
        v.setCreatedByName("系统初始化");
        promptVersionMapper.insert(v);
    }

    /** 运行追踪 / 评测权限点，授 ADMIN / MODELER / ORG_ADMIN（幂等） */
    private void ensureObserveEvalPerm() {
        SysPermission observe = ensurePerm("observe:view", "运行追踪", "运行追踪", "MENU", 48);
        SysPermission evalView = ensurePerm("eval:view", "效果评测", "效果评测", "MENU", 49);
        SysPermission evalEdit = ensurePerm("eval:edit", "评测编辑", "效果评测", "BUTTON", 50);
        grantRolePerms(observe, "ADMIN", "MODELER", "ORG_ADMIN");
        grantRolePerms(evalView, "ADMIN", "MODELER", "ORG_ADMIN");
        grantRolePerms(evalEdit, "ADMIN", "MODELER", "ORG_ADMIN");
    }

    /** 多本体域：agent 表补 domain_ids 列并从旧 domain_id 回填（幂等，等价于 sql/11_agent_multi_domain.sql） */
    private void ensureAgentMultiDomainColumn() {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = 'agent' AND COLUMN_NAME = 'domain_ids'", Integer.class);
        if (cnt != null && cnt == 0) {
            jdbcTemplate.execute("ALTER TABLE agent ADD COLUMN domain_ids JSON NULL "
                    + "COMMENT '绑定的本体域 id 数组，如 [1,2]；domain_id 保留为第一个域' AFTER domain_id");
            jdbcTemplate.update("UPDATE agent SET domain_ids = JSON_ARRAY(domain_id) "
                    + "WHERE domain_id IS NOT NULL AND domain_ids IS NULL");
            log.info("agent.domain_ids column ensured");
        }
    }

    /** 工作流型智能体：agent 表补 workflow_id 列（幂等，等价于 sql/15_agent_workflow.sql） */
    private void ensureAgentWorkflowColumn() {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = 'agent' AND COLUMN_NAME = 'workflow_id'", Integer.class);
        if (cnt != null && cnt == 0) {
            jdbcTemplate.execute("ALTER TABLE agent ADD COLUMN workflow_id BIGINT NULL "
                    + "COMMENT '绑定的工作流 id（工作流型智能体，非空时对话按工作流执行）' AFTER tool_mode");
            log.info("agent.workflow_id column ensured");
        }
    }

    /** 向量召回：kb_chunk 表补 embedding / embedding_model / embedding_dim 列（幂等，等价于 sql/16_kb_embedding.sql） */
    private void ensureKbEmbeddingColumns() {
        addColumnIfMissing("kb_chunk", "embedding",
                "LONGBLOB NULL COMMENT '切片向量：float32 小端字节序，维度见 embedding_dim' AFTER content");
        addColumnIfMissing("kb_chunk", "embedding_model",
                "VARCHAR(64) NULL COMMENT '生成该向量的 embedding 模型名' AFTER embedding");
        addColumnIfMissing("kb_chunk", "embedding_dim",
                "INT NULL COMMENT '向量维度' AFTER embedding_model");
    }

    /** 源文件存储：kb_document 表补 storage_key / file_hash 列（幂等，等价于 sql/23_kb_source_file.sql） */
    private void ensureKbStorageColumns() {
        addColumnIfMissing("kb_document", "storage_key",
                "VARCHAR(255) NULL COMMENT 'MinIO 源文件对象 key；NULL 表示未保存源文件' AFTER raw_text");
        addColumnIfMissing("kb_document", "file_hash",
                "CHAR(64) NULL COMMENT '源文件 SHA-256（hex）' AFTER storage_key");
    }

    /** MCP 服务：建 mcp_server 表 + tool_def 补 server_id / remote_name 列（幂等，等价于 sql/24_mcp.sql） */
    private void ensureMcpTables() {
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS mcp_server (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "org_id BIGINT NOT NULL DEFAULT 0 COMMENT '所属组织'," +
                "name VARCHAR(64) NOT NULL COMMENT 'MCP 服务名称'," +
                "transport VARCHAR(16) NOT NULL DEFAULT 'HTTP' COMMENT '传输方式：HTTP = Streamable HTTP'," +
                "endpoint VARCHAR(500) NOT NULL COMMENT 'MCP 端点（Streamable HTTP）'," +
                "auth_type VARCHAR(10) NOT NULL DEFAULT 'NONE' COMMENT '认证方式：NONE / BEARER / HEADER'," +
                "auth_enc TEXT NULL COMMENT '认证密文（enc:v1:）：BEARER 令牌密文 / HEADER 请求头 JSON 密文'," +
                "status TINYINT NOT NULL DEFAULT 1 COMMENT '1启用 0停用'," +
                "last_sync_at DATETIME NULL COMMENT '最近一次成功同步时间'," +
                "last_error VARCHAR(500) NULL COMMENT '最近一次同步 / 连接失败原因'," +
                "created_by BIGINT NULL COMMENT '创建人 user_id'," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id)," +
                "UNIQUE KEY uk_mcp_name (name)," +
                "KEY idx_mcp_org (org_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='MCP 服务'");
        addColumnIfMissing("tool_def", "server_id",
                "BIGINT NULL COMMENT 'MCP 工具所属 MCP 服务 id' AFTER params_json");
        addColumnIfMissing("tool_def", "remote_name",
                "VARCHAR(128) NULL COMMENT 'MCP 服务端工具原始名称' AFTER server_id");
    }

    /** MCP：补 tool:mcp 权限点，并授予 ADMIN / MODELER / ORG_ADMIN（幂等） */
    private void ensureMcpPerm() {
        SysPermission mcp = sysPermissionMapper.getByCode("tool:mcp");
        if (mcp == null) {
            mcp = new SysPermission();
            mcp.setCode("tool:mcp");
            mcp.setName("MCP 服务管理");
            mcp.setModule("工具");
            mcp.setType("BUTTON");
            mcp.setSort(33);
            sysPermissionMapper.insert(mcp);
            log.info("tool:mcp permission ensured");
        }
        grantRolePerms(mcp, "ADMIN", "MODELER", "ORG_ADMIN");
    }

    private void addColumnIfMissing(String table, String column, String definition) {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = ? AND COLUMN_NAME = ?", Integer.class, table, column);
        if (cnt != null && cnt == 0) {
            jdbcTemplate.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
            log.info("{}.{} column ensured", table, column);
        }
    }

    /** 幂等删索引（存在才删） */
    private void dropIndexIfExists(String table, String index) {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = ? AND INDEX_NAME = ?", Integer.class, table, index);
        if (cnt != null && cnt > 0) {
            jdbcTemplate.execute("ALTER TABLE " + table + " DROP INDEX " + index);
            log.info("{}.{} index dropped", table, index);
        }
    }

    /** 幂等建唯一键 */
    private void addUniqueKeyIfMissing(String table, String index, String columns) {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = ? AND INDEX_NAME = ?", Integer.class, table, index);
        if (cnt != null && cnt == 0) {
            jdbcTemplate.execute("ALTER TABLE " + table + " ADD UNIQUE KEY " + index + " (" + columns + ")");
            log.info("{}.{} unique key ensured", table, index);
        }
    }

    /** 幂等建索引（MySQL 不支持 CREATE INDEX IF NOT EXISTS，用 information_schema 判断） */
    private void addIndexIfMissing(String table, String index, String definition) {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME = ? AND INDEX_NAME = ?", Integer.class, table, index);
        if (cnt != null && cnt == 0) {
            jdbcTemplate.execute("CREATE INDEX " + index + " ON " + table + " (" + definition + ")");
            log.info("{}.{} index ensured", table, index);
        }
    }

    /** 本体命名空间分层字段（幂等补列 + 历史数据回填，等价于 sql/19_ontology_namespace_version.sql 第一段） */
    private void ensureOntologyNamespaceColumns() {
        addColumnIfMissing("ont_domain", "parent_id", "BIGINT NULL COMMENT '父域 id；NULL 表示根节点' AFTER description");
        addColumnIfMissing("ont_domain", "path", "VARCHAR(512) NOT NULL DEFAULT '' COMMENT '物化路径，如 /1/7/12/' AFTER parent_id");
        addColumnIfMissing("ont_domain", "level", "INT NOT NULL DEFAULT 0 COMMENT '层级深度，根为 0' AFTER path");
        addColumnIfMissing("ont_domain", "namespace_type", "VARCHAR(16) NOT NULL DEFAULT 'DOMAIN' COMMENT 'ROOT 根 / SHARED 共享语义 / DOMAIN 业务域' AFTER level");
        addColumnIfMissing("ont_domain", "sort_no", "INT NOT NULL DEFAULT 0 COMMENT '同级排序号' AFTER namespace_type");
        addIndexIfMissing("ont_domain", "idx_domain_path", "path");
        addIndexIfMissing("ont_domain", "idx_domain_parent", "parent_id");
        // 历史数据回填：已有域一律视为根节点（path = /id/，level = 0）
        jdbcTemplate.update("UPDATE ont_domain SET path = CONCAT('/', id, '/'), level = 0, parent_id = NULL "
                + "WHERE parent_id IS NULL AND (path IS NULL OR path = '' OR path NOT LIKE CONCAT('/%', id, '/%'))");
        // 规范化：确保 path 首尾都有斜杠
        jdbcTemplate.update("UPDATE ont_domain SET path = CONCAT('/', TRIM(BOTH '/' FROM path), '/') "
                + "WHERE path IS NOT NULL AND (path NOT LIKE '/%' OR path NOT LIKE '%/')");
        log.info("ontology namespace columns ensured");
    }

    /** 本体版本表 + 类型表版本列（幂等，等价于 sql/19_ontology_namespace_version.sql 第二、三段） */
    private void ensureOntologyVersionTable() {
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS ont_version (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "domain_id BIGINT NOT NULL," +
                "version_no INT NOT NULL," +
                "version_label VARCHAR(64) NULL," +
                "status VARCHAR(16) NOT NULL DEFAULT 'DRAFT'," +
                "snapshot_json MEDIUMTEXT NULL," +
                "sha256 VARCHAR(64) NULL," +
                "type_count INT NOT NULL DEFAULT 0," +
                "relation_count INT NOT NULL DEFAULT 0," +
                "change_note VARCHAR(512) NULL," +
                "published_by BIGINT NULL," +
                "published_at DATETIME NULL," +
                "created_by BIGINT NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id)," +
                "UNIQUE KEY uk_ont_version_domain_no (domain_id, version_no)," +
                "KEY idx_ont_version_domain (domain_id)," +
                "KEY idx_ont_version_status (domain_id, status)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体版本'");
        addColumnIfMissing("ont_object_type", "version_id", "BIGINT NOT NULL DEFAULT 0 COMMENT '所属版本 id；0 表示当前草稿' AFTER domain_id");
        addColumnIfMissing("ont_relation_type", "version_id", "BIGINT NOT NULL DEFAULT 0 COMMENT '所属版本 id；0 表示当前草稿' AFTER domain_id");
        addColumnIfMissing("ont_object_type", "properties_json", "JSON NULL COMMENT '属性定义' AFTER description");
        addIndexIfMissing("ont_object_type", "idx_ot_version", "version_id");
        addIndexIfMissing("ont_relation_type", "idx_rt_version", "version_id");
        // 唯一键改为 (domain_id, version_id, code)：同一版本内 code 唯一，草稿行与各版本行可并存
        dropIndexIfExists("ont_object_type", "uk_ot_domain_code");
        dropIndexIfExists("ont_relation_type", "uk_rt_domain_code");
        addUniqueKeyIfMissing("ont_object_type", "uk_ot_domain_version_code", "domain_id, version_id, code");
        addUniqueKeyIfMissing("ont_relation_type", "uk_rt_domain_version_code", "domain_id, version_id, code");
        log.info("ontology version table ensured");    }

    /** 本体变更申请单表（幂等，等价于 sql/20_ontology_change.sql + sql/21_ontology_fix_change.sql） */
    private void ensureOntologyChangeTable() {
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS ont_change (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "domain_id BIGINT NOT NULL," +
                "version_label VARCHAR(64) NULL," +
                "change_note VARCHAR(512) NULL," +
                "role_code VARCHAR(40) NOT NULL," +
                "status VARCHAR(16) NOT NULL DEFAULT 'PENDING'," +
                "change_type VARCHAR(16) NOT NULL DEFAULT 'SCHEMA' COMMENT 'SCHEMA 模型变更 / DATA_FIX 数据修复'," +
                "source_type VARCHAR(16) NULL COMMENT '来源类型：ANOMALY'," +
                "source_instance_id BIGINT NULL COMMENT '来源实例 id（异常）'," +
                "source_instance_name VARCHAR(128) NULL COMMENT '来源实例名称'," +
                "source_snapshot_json MEDIUMTEXT NULL COMMENT '来源实例快照 JSON'," +
                "fix_json MEDIUMTEXT NULL COMMENT '修复草稿内容 JSON：{fixes:[...]}'," +
                "suggestion_text MEDIUMTEXT NULL COMMENT '智能体解读建议原文'," +
                "agent_id BIGINT NULL COMMENT '生成建议的智能体'," +
                "agent_name VARCHAR(64) NULL," +
                "conversation_id BIGINT NULL COMMENT '关联智能体对话 id'," +
                "before_json MEDIUMTEXT NULL," +
                "after_json MEDIUMTEXT NOT NULL," +
                "diff_json MEDIUMTEXT NULL," +
                "snapshot_sha256 VARCHAR(64) NULL," +
                "summary VARCHAR(512) NULL," +
                "type_added INT NOT NULL DEFAULT 0," +
                "type_updated INT NOT NULL DEFAULT 0," +
                "type_removed INT NOT NULL DEFAULT 0," +
                "rel_added INT NOT NULL DEFAULT 0," +
                "rel_updated INT NOT NULL DEFAULT 0," +
                "rel_removed INT NOT NULL DEFAULT 0," +
                "submitter_id BIGINT NULL," +
                "submitter_name VARCHAR(64) NULL," +
                "approver_id BIGINT NULL," +
                "approver_name VARCHAR(64) NULL," +
                "decision_comment VARCHAR(512) NULL," +
                "decided_at DATETIME NULL," +
                "version_id BIGINT NULL," +
                "version_tag VARCHAR(32) NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id)," +
                "KEY idx_ont_change_domain (domain_id, status)," +
                "KEY idx_ont_change_status (status, role_code)," +
                "KEY idx_ont_change_submitter (submitter_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体变更申请单'");
        // 数据修复型变更单字段（历史库补列；顺序新增以保证 AFTER 引用列存在）
        addColumnIfMissing("ont_change", "change_type", "VARCHAR(16) NOT NULL DEFAULT 'SCHEMA' COMMENT 'SCHEMA 模型变更 / DATA_FIX 数据修复' AFTER status");
        addColumnIfMissing("ont_change", "source_type", "VARCHAR(16) NULL COMMENT '来源类型：ANOMALY' AFTER change_type");
        addColumnIfMissing("ont_change", "source_instance_id", "BIGINT NULL COMMENT '来源实例 id（异常）' AFTER source_type");
        addColumnIfMissing("ont_change", "source_instance_name", "VARCHAR(128) NULL COMMENT '来源实例名称' AFTER source_instance_id");
        addColumnIfMissing("ont_change", "source_snapshot_json", "MEDIUMTEXT NULL COMMENT '来源实例快照 JSON' AFTER source_instance_name");
        addColumnIfMissing("ont_change", "fix_json", "MEDIUMTEXT NULL COMMENT '修复草稿内容 JSON：{fixes:[...]}' AFTER source_snapshot_json");
        addColumnIfMissing("ont_change", "suggestion_text", "MEDIUMTEXT NULL COMMENT '智能体解读建议原文' AFTER fix_json");
        addColumnIfMissing("ont_change", "agent_id", "BIGINT NULL COMMENT '生成建议的智能体' AFTER suggestion_text");
        addColumnIfMissing("ont_change", "agent_name", "VARCHAR(64) NULL AFTER agent_id");
        addColumnIfMissing("ont_change", "conversation_id", "BIGINT NULL COMMENT '关联智能体对话 id' AFTER agent_name");
        log.info("ontology change table ensured");
    }

    /** 本体变更审批权限点 ontology:approve，授 ADMIN / MODELER / ORG_ADMIN（幂等） */
    private void ensureOntologyChangePerm() {
        SysPermission approve = ensurePerm("ontology:approve", "本体变更审批", "本体", "BUTTON", 12);
        grantRolePerms(approve, "ADMIN", "MODELER", "ORG_ADMIN");
    }

    /** 审查指标规则表（幂等，等价于 sql/13_review_rule.sql） */
    private void ensureReviewRuleTable() {        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS review_rule (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "domain_id BIGINT NOT NULL," +
                "code VARCHAR(64) NOT NULL," +
                "name VARCHAR(128) NOT NULL," +
                "object_type_id BIGINT NOT NULL," +
                "field_key VARCHAR(128) NOT NULL," +
                "operator VARCHAR(16) NOT NULL," +
                "threshold DECIMAL(18,4) NOT NULL," +
                "threshold2 DECIMAL(18,4) NULL," +
                "severity VARCHAR(16) NOT NULL DEFAULT '中'," +
                "anomaly_name VARCHAR(128) NULL," +
                "anomaly_desc VARCHAR(512) NULL," +
                "policy_code VARCHAR(64) NULL," +
                "status TINYINT NOT NULL DEFAULT 1," +
                "last_run_at DATETIME NULL," +
                "last_hit_count INT NULL," +
                "created_by BIGINT NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id)," +
                "UNIQUE KEY uk_review_rule_domain_code (domain_id, code)," +
                "KEY idx_review_rule_domain (domain_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体审查指标规则（阈值 -> 自动生成异常实例）'");
    }

    /** 审查规则扩展：文本比较 / 跨字段比较 / 修复目标字段与合规值（幂等，等价于 sql/22_review_rule_extended.sql） */
    private void ensureReviewRuleExtendedColumns() {
        addColumnIfMissing("review_rule", "value_type",
                "VARCHAR(16) NOT NULL DEFAULT 'NUMERIC' COMMENT '比较类型：NUMERIC 数值 / TEXT 文本 / CROSS_FIELD 同实例跨字段' AFTER field_key");
        addColumnIfMissing("review_rule", "text_value",
                "VARCHAR(512) NULL COMMENT '文本比较目标值（TEXT 用）' AFTER threshold2");
        addColumnIfMissing("review_rule", "compare_field",
                "VARCHAR(128) NULL COMMENT '跨字段比较的另一属性名（CROSS_FIELD 用）' AFTER text_value");
        addColumnIfMissing("review_rule", "fix_field",
                "VARCHAR(128) NULL COMMENT '修复写入的属性名，默认等于 field_key' AFTER compare_field");
        addColumnIfMissing("review_rule", "fix_value",
                "VARCHAR(512) NULL COMMENT '文本规则的合规值（TEXT 用，跨字段规则可覆盖边界值）' AFTER fix_field");
    }

    /** 合同审查域演示数据（幂等）：本体域「合同管理」（结构；实例/边由数据源 contract_db 经 SQL 映射同步）
     *  + 制度库「合同审查制度库（演示）」+ 智能体「合同审查助手」 */
    private void ensureContractDemo() throws Exception {
        SysOrg hq = sysOrgMapper.getByCode("HQ");
        Long orgId = hq != null ? hq.getId() : 1L;
        SysUser admin = sysUserMapper.getByUsername("admin");
        Long adminId = admin == null ? null : admin.getId();

        Domain domain = domainMapper.getByCode("contract");
        if (domain == null) {
            Domain d = new Domain();
            d.setCode("contract");
            d.setName("合同管理");
            d.setDescription("示例域：合同-相对方-招标项目-条款-异常-制度 六类对象，演示合同条款审查与异常定位");
            domain = service.createDomain(d);
            Long id = domain.getId();
            ObjectType contract = objType(id, "CONTRACT", "合同", "#4E7FFF", "公司对外签订的各类合同");
            ObjectType party = objType(id, "PARTY", "相对方", "#67C23A", "合同相对方、投标人等外部主体");
            ObjectType project = objType(id, "PROJECT", "招标项目", "#E6A23C", "采购 / 工程招标项目");
            ObjectType clause = objType(id, "CLAUSE", "条款", "#909399", "合同中的关键条款");
            ObjectType anomaly = objType(id, "ANOMALY", "异常", "#F56C6C", "合同审查发现的异常或风险点");
            ObjectType policy = objType(id, "POLICY", "制度", "#A855F7", "审查依据的管理制度");

            relType(id, "SIGNED_WITH", "签约方", contract, party, "合同的签约相对方");
            relType(id, "BID_FOR", "参与投标", party, project, "相对方参与该招标项目");
            relType(id, "FROM_PROJECT", "对应项目", contract, project, "合同对应的招标项目");
            relType(id, "CONTAINS", "包含条款", contract, clause, "合同包含的条款");
            relType(id, "HIT_ANOMALY", "命中异常", clause, anomaly, "条款审查发现的异常");
            relType(id, "PARTY_HIT_ANOMALY", "关联异常", party, anomaly, "相对方关联的审查异常");
            relType(id, "VIOLATES", "违反制度", anomaly, policy, "异常违反的制度依据");
            log.info("contract demo domain schema initialized");
        }

        ensureContractDataSync(domain, adminId);

        KbBase kb = kbBaseMapper.getByCode("contract-review");
        if (kb == null) {
            KbBase b = new KbBase();
            b.setOrgId(orgId);
            b.setCode("contract-review");
            b.setName("合同审查制度库（演示）");
            b.setDescription("内置合同审查要点示例文档（含表格），可直接检索或继续上传合同、招投标制度等 docx / pdf / txt / md");
            b.setStatus(1);
            kbBaseMapper.insert(b);
            ClassPathResource res = new ClassPathResource("demo/contract-review.md");
            try (InputStream in = res.getInputStream()) {
                kbService.saveDocument(b, "合同审查要点与制度依据（示例）.md", in.readAllBytes(), adminId);
            }
            kb = kbBaseMapper.get(b.getId());
            log.info("contract demo kb initialized");
        }

        if (agentMapper.getByOrgAndName(orgId, "合同审查助手") == null) {
            List<Long> toolIds = new ArrayList<>();
            for (ToolDef t : toolDefMapper.listAll()) {
                if (ToolService.TYPE_BUILTIN.equalsIgnoreCase(t.getType())
                        && Integer.valueOf(1).equals(t.getStatus())
                        && (ToolService.CODE_KB_SEARCH.equals(t.getCode())
                        || ToolService.CODE_ONT_SEARCH.equals(t.getCode()))) {
                    toolIds.add(t.getId());
                }
            }
            Agent a = new Agent();
            a.setOrgId(orgId);
            a.setName("合同审查助手");
            a.setDescription("结合合同审查制度库与合同管理本体（合同 / 相对方 / 招标项目 / 条款 / 异常 / 制度），审查条款并定位异常与制度依据");
            a.setSystemPrompt(CONTRACT_AGENT_PROMPT);
            a.setKbIds(kb == null ? null : "[" + kb.getId() + "]");
            a.setDomainId(domain == null ? null : domain.getId());
            a.setDomainIds(domain == null ? null : "[" + domain.getId() + "]");
            a.setToolIds(toolIds.isEmpty() ? null : toolIds.toString());
            a.setToolMode(AgentService.TOOL_MODE_AUTO);
            a.setTopK(4);
            a.setOntTopK(12);
            a.setStatus(1);
            a.setCreatedBy(adminId);
            agentMapper.insert(a);
            log.info("contract demo agent initialized");
        }

        // 只读异常解读智能体：配合图谱「问智能体」，以种子实例邻域为唯一上下文（不绑知识库、不绑工具）
        if (agentMapper.getByOrgAndName(orgId, "异常解读助手") == null) {
            Agent a = new Agent();
            a.setOrgId(orgId);
            a.setName("异常解读助手");
            a.setDescription("只读解读图谱中的异常实例：结合命中对象、来源规则、实测值与阈值、关联条款/合同/相对方与制度依据，说明原因并给出处理建议（不绑定知识库与工具）");
            a.setSystemPrompt(ANOMALY_AGENT_PROMPT);
            a.setDomainId(domain == null ? null : domain.getId());
            a.setDomainIds(domain == null ? null : "[" + domain.getId() + "]");
            a.setToolMode(AgentService.TOOL_MODE_AUTO);
            a.setTopK(4);
            a.setOntTopK(14);
            a.setStatus(1);
            a.setCreatedBy(adminId);
            agentMapper.insert(a);
            log.info("anomaly explain agent initialized");
        }
    }

    private static final String CONTRACT_DS_CODE = "contract-db";
    private static final String CONTRACT_DB_NAME = "contract_db";

    /**
     * 合同演示域数据同步（幂等）：
     * 1. contract_db 演示业务库不存在时执行内置脚本 demo/contract-db.sql 建表灌数；
     * 2. 演示库结构/数据升级：contract_clause 补数值字段（预付款比例/质保期/违约金日比例），
     *    删除旧外部异常表（contract_anomaly / clause_anomaly / party_anomaly / anomaly_policy）——异常一律由本系统指标规则检测生成；
     * 3. 确保数据源「合同业务库（演示）」（编码 contract-db）与 5 个实例映射 + 4 个关系映射存在（纯业务数据），
     *    条款映射升级为带数值字段；清理旧的外部异常映射及外部异常实例/边；
     * 4. 首次启动 / 升级 / 存在早期手工种子数据时做一次全量同步（清理旧手工实例/边）；
     * 5. 首次写入 3 条合同审查指标规则（预付款比例 > 30、质保期 < 24 月、违约金日比例 > 0.05），并执行检测生成异常。
     * 之后由页面「SQL 映射 → 同步」（同步后自动重跑规则）与「指标规则 → 执行检测」按需维护。
     */
    private void ensureContractDataSync(Domain domain, Long adminId) {
        boolean dbCreated = false;
        try {
            Integer dbExists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = ?",
                    Integer.class, CONTRACT_DB_NAME);
            if (dbExists == null || dbExists == 0) {
                executeSqlScript(new ClassPathResource("demo/contract-db.sql"));
                dbCreated = true;
                log.info("contract demo business database contract_db initialized");
            }
        } catch (Exception e) {
            log.warn("contract_db init skipped: {}", e.getMessage());
            return;
        }

        boolean dbUpgraded = upgradeContractDemoDb();

        OntDatasource ds = ontDatasourceMapper.getByCode(CONTRACT_DS_CODE);
        if (ds == null) {
            OntDatasource d = new OntDatasource();
            d.setCode(CONTRACT_DS_CODE);
            d.setName("合同业务库（演示）");
            d.setDbType("mysql");
            d.setJdbcUrl(resolveContractJdbcUrl());
            d.setUsername(platformDbUser);
            d.setPasswordEnc(dsCrypto.encrypt(platformDbPassword));
            d.setStatus(1);
            d.setCreatedBy(adminId);
            ontDatasourceMapper.insert(d);
            ds = ontDatasourceMapper.getByCode(CONTRACT_DS_CODE);
            log.info("contract demo datasource ensured");
        }

        Long domainId = domain.getId();
        Long dsId = ds.getId();
        Map<String, ObjectType> types = new HashMap<>();
        for (ObjectType t : objectTypeMapper.listByDomain(domainId)) types.put(t.getCode(), t);
        Map<String, RelationType> rels = new HashMap<>();
        for (RelationType r : relationTypeMapper.listByDomain(domainId)) rels.put(r.getCode(), r);

        boolean mappingUpgraded = false;
        mappingUpgraded |= ensureInstanceMapping(domainId, dsId, types.get("CONTRACT"), "合同 → CONTRACT",
                "SELECT contract_code, contract_name, contract_type, amount, sign_date FROM contract",
                "contract_code", "contract_name",
                props("合同编号", "contract_code", "合同类型", "contract_type", "合同金额", "amount", "签订日期", "sign_date"),
                adminId);
        mappingUpgraded |= ensureInstanceMapping(domainId, dsId, types.get("PARTY"), "相对方 → PARTY",
                "SELECT party_code, party_name, credit_code, capital, qualification, contact, phone, risk_level FROM party",
                "party_code", "party_name",
                props("统一社会信用代码", "credit_code", "注册资本", "capital", "资质", "qualification",
                        "联系人", "contact", "联系电话", "phone", "风险等级", "risk_level"),
                adminId);
        mappingUpgraded |= ensureInstanceMapping(domainId, dsId, types.get("PROJECT"), "招标项目 → PROJECT",
                "SELECT bid_no, project_name, budget, bid_method, winner FROM bid_project",
                "bid_no", "project_name",
                props("招标编号", "bid_no", "预算金额", "budget", "招标方式", "bid_method", "中标方", "winner"),
                adminId);
        mappingUpgraded |= ensureInstanceMapping(domainId, dsId, types.get("CLAUSE"), "条款 → CLAUSE",
                "SELECT c.clause_code, c.clause_name, ct.contract_name, c.content, c.prepay_ratio, c.warranty_months, c.penalty_daily_rate "
                        + "FROM contract_clause c JOIN contract ct ON ct.contract_code = c.contract_code",
                "clause_code", "clause_name",
                props("所属合同", "contract_name", "约定内容", "content",
                        "预付款比例(%)", "prepay_ratio", "质保期(月)", "warranty_months",
                        "违约金日比例(%)", "penalty_daily_rate"),
                adminId);
        mappingUpgraded |= ensureInstanceMapping(domainId, dsId, types.get("POLICY"), "制度 → POLICY",
                "SELECT policy_code, policy_name, doc_no FROM policy",
                "policy_code", "policy_name",
                props("文号", "doc_no"),
                adminId);

        ensureEdgeMapping(domainId, dsId, rels.get("SIGNED_WITH"), "签约方 → SIGNED_WITH",
                "SELECT contract_code AS src_key, party_code AS dst_key FROM contract_party", adminId);
        ensureEdgeMapping(domainId, dsId, rels.get("BID_FOR"), "参与投标 → BID_FOR",
                "SELECT party_code AS src_key, project_bid_no AS dst_key FROM party_project", adminId);
        ensureEdgeMapping(domainId, dsId, rels.get("FROM_PROJECT"), "对应项目 → FROM_PROJECT",
                "SELECT contract_code AS src_key, project_bid_no AS dst_key FROM contract_project", adminId);
        ensureEdgeMapping(domainId, dsId, rels.get("CONTAINS"), "包含条款 → CONTAINS",
                "SELECT contract_code AS src_key, clause_code AS dst_key FROM contract_clause", adminId);

        // 异常不再从外部同步：移除历史外部异常映射、外部异常实例及其边（规则生成的 RULE: 异常保留）
        int removedMappings = removeExternalAnomalyMappings(domainId);
        int removedExternalAnomalies = removeExternalAnomalyInstances(domainId);
        if (removedMappings > 0 || removedExternalAnomalies > 0) {
            log.info("contract demo external anomaly cleanup: removed {} mappings, {} external anomaly instances",
                    removedMappings, removedExternalAnomalies);
            mappingUpgraded = true;
        }

        migrateManualContractSeed(domainId, dbCreated || dbUpgraded || mappingUpgraded);
        ensureContractReviewRules(domainId, types, adminId);
        reviewRuleService.runDomainQuietly(domainId);
    }

    /** 清理旧的外部异常 SQL 映射（异常表已从演示库删除；异常改由指标规则生成） */
    private int removeExternalAnomalyMappings(Long domainId) {
        List<String> names = List.of("异常 → ANOMALY", "命中异常 → HIT_ANOMALY",
                "关联异常 → PARTY_HIT_ANOMALY", "违反制度 → VIOLATES");
        int removed = 0;
        for (String name : names) {
            OntMapping m = ontMappingMapper.getByDomainAndName(domainId, name);
            if (m == null) continue;
            ontMappingMapper.delete(m.getId());
            ontSyncLogMapper.deleteByMapping(m.getId());
            removed++;
        }
        return removed;
    }

    /** 清理外部同步写入的异常实例（external_key 非 RULE: 前缀的 ANOMALY 实例）及其关联边；规则生成的异常保留 */
    private int removeExternalAnomalyInstances(Long domainId) {
        ObjectType anomalyType = null;
        for (ObjectType t : objectTypeMapper.listByDomain(domainId)) {
            if ("ANOMALY".equalsIgnoreCase(t.getCode())) {
                anomalyType = t;
                break;
            }
        }
        if (anomalyType == null) return 0;
        int removed = 0;
        for (OntInstance inst : ontInstanceMapper.list(domainId, anomalyType.getId())) {
            String key = inst.getExternalKey();
            if (key == null || key.startsWith("RULE:")) continue;
            for (OntEdge e : ontEdgeMapper.listByInstance(inst.getId())) {
                ontEdgeMapper.delete(e.getId());
                graphStore.deleteEdge(e.getId());
            }
            ontInstanceMapper.delete(inst.getId());
            graphStore.deleteInstance(inst.getId());
            removed++;
        }
        return removed;
    }

    /** 演示业务库升级（幂等）：contract_clause 补数值字段并回填演示值；删除外部表中改由规则判定的阈值类旧异常行 */
    private boolean upgradeContractDemoDb() {
        boolean changed = false;
        try (Connection conn = DriverManager.getConnection(resolveContractJdbcUrl(), platformDbUser, platformDbPassword);
             Statement st = conn.createStatement()) {
            if (!columnExists(conn, CONTRACT_DB_NAME, "contract_clause", "prepay_ratio")) {
                st.execute("ALTER TABLE contract_clause ADD COLUMN prepay_ratio DECIMAL(6,2) NULL COMMENT '预付款比例(%)' AFTER content");
                st.execute("ALTER TABLE contract_clause ADD COLUMN warranty_months INT NULL COMMENT '质保期(月)' AFTER prepay_ratio");
                st.execute("ALTER TABLE contract_clause ADD COLUMN penalty_daily_rate DECIMAL(6,4) NULL COMMENT '违约金日比例(%)' AFTER warranty_months");
                changed = true;
                log.info("contract demo db upgraded: clause numeric columns added");
            }
            int filled = 0;
            filled += st.executeUpdate("UPDATE contract_clause SET prepay_ratio = 40 WHERE clause_code = 'CL-001' AND prepay_ratio IS NULL");
            filled += st.executeUpdate("UPDATE contract_clause SET warranty_months = 12 WHERE clause_code = 'CL-002' AND warranty_months IS NULL");
            filled += st.executeUpdate("UPDATE contract_clause SET penalty_daily_rate = 0.1 WHERE clause_code = 'CL-003' AND penalty_daily_rate IS NULL");
            if (filled > 0) {
                changed = true;
                log.info("contract demo db upgraded: {} clause numeric values filled", filled);
            }
            // 外部异常表整体删除：异常一律由本系统指标规则检测生成
            int dropped = 0;
            for (String table : new String[]{"contract_anomaly", "clause_anomaly", "party_anomaly", "anomaly_policy"}) {
                if (tableExists(conn, CONTRACT_DB_NAME, table)) {
                    st.execute("DROP TABLE IF EXISTS " + table);
                    dropped++;
                }
            }
            if (dropped > 0) {
                changed = true;
                log.info("contract demo db upgraded: {} external anomaly tables dropped", dropped);
            }
        } catch (Exception e) {
            log.warn("contract demo db upgrade skipped: {}", e.getMessage());
        }
        return changed;
    }

    private boolean columnExists(Connection conn, String schema, String table, String column) throws Exception {
        try (var ps = conn.prepareStatement("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
            ps.setString(1, schema);
            ps.setString(2, table);
            ps.setString(3, column);
            try (var rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private boolean tableExists(Connection conn, String schema, String table) throws Exception {
        try (var ps = conn.prepareStatement("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?")) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (var rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    /** 写入合同审查演示指标规则（仅首次：本域还没有任何规则时） */
    private void ensureContractReviewRules(Long domainId, Map<String, ObjectType> types, Long adminId) {
        if (reviewRuleMapper.countByDomain(domainId) > 0) return;
        ObjectType clause = types.get("CLAUSE");
        if (clause == null) return;
        insertReviewRule(domainId, clause.getId(), "R-CONTRACT-001", "预付款比例过高",
                "预付款比例(%)", "GT", "30", null, "高", "预付款比例过高",
                "{name}：预付款比例为 {value}%，超过制度规定的 {threshold}% 上限", "PO-001", adminId);
        insertReviewRule(domainId, clause.getId(), "R-CONTRACT-002", "质保期不足",
                "质保期(月)", "LT", "24", null, "中", "质保期不足",
                "{name}：质保期 {value} 个月，低于制度要求的 {threshold} 个月（2 年）", "PO-001", adminId);
        insertReviewRule(domainId, clause.getId(), "R-CONTRACT-003", "违约金比例偏高",
                "违约金日比例(%)", "GT", "0.05", null, "中", "违约金比例偏高",
                "{name}：逾期违约金每日 {value}%，超过制度规定的 {threshold}% 上限", "PO-001", adminId);
        log.info("contract demo review rules initialized");
    }

    private void insertReviewRule(Long domainId, Long objectTypeId, String code, String name, String fieldKey,
                                  String operator, String threshold, String threshold2, String severity,
                                  String anomalyName, String anomalyDesc, String policyCode, Long adminId) {
        ReviewRule r = new ReviewRule();
        r.setDomainId(domainId);
        r.setCode(code);
        r.setName(name);
        r.setObjectTypeId(objectTypeId);
        r.setFieldKey(fieldKey);
        r.setValueType(ReviewRuleService.VALUE_NUMERIC);
        r.setOperator(operator);
        r.setThreshold(new BigDecimal(threshold));
        r.setThreshold2(threshold2 == null ? null : new BigDecimal(threshold2));
        r.setSeverity(severity);
        r.setAnomalyName(anomalyName);
        r.setAnomalyDesc(anomalyDesc);
        r.setPolicyCode(policyCode);
        r.setStatus(1);
        r.setCreatedBy(adminId);
        reviewRuleMapper.insert(r);
    }

    /** 首次启动 / 升级 / 从早期手工种子数据迁移：同步实例 → 清理手工旧数据 → 同步边 */
    private void migrateManualContractSeed(Long domainId, boolean forceSync) {
        List<OntInstance> instances = ontInstanceMapper.list(domainId, null);
        List<OntEdge> edges = ontEdgeMapper.listByDomain(domainId);
        long syncedInst = instances.stream().filter(i -> i.getExternalKey() != null).count();
        long syncedEdge = edges.stream().filter(e -> e.getExternalKey() != null).count();
        boolean manualInst = instances.stream().anyMatch(i -> i.getExternalKey() == null);
        boolean manualEdge = edges.stream().anyMatch(e -> e.getExternalKey() == null);
        List<OntMapping> mappings = ontMappingMapper.listByDomain(domainId);
        boolean hasEdgeMapping = mappings.stream().anyMatch(m -> "EDGE".equals(m.getKind()));
        if (!forceSync && syncedInst > 0 && !manualInst && !manualEdge && (!hasEdgeMapping || syncedEdge > 0)) {
            return;
        }

        if (!syncMappings(mappings, "INSTANCE")) return;
        if (manualInst || manualEdge) {
            int delEdges = 0, delInst = 0;
            for (OntEdge e : ontEdgeMapper.listByDomain(domainId)) {
                if (e.getExternalKey() != null) continue;
                ontEdgeMapper.delete(e.getId());
                graphStore.deleteEdge(e.getId());
                delEdges++;
            }
            for (OntInstance i : ontInstanceMapper.list(domainId, null)) {
                if (i.getExternalKey() != null) continue;
                ontInstanceMapper.delete(i.getId());
                graphStore.deleteInstance(i.getId());
                delInst++;
            }
            log.info("contract demo manual seed data migrated to datasource sync: removed {} instances, {} edges",
                    delInst, delEdges);
        }
        syncMappings(mappings, "EDGE");
    }

    private boolean syncMappings(List<OntMapping> mappings, String kind) {
        boolean ok = true;
        for (OntMapping m : mappings) {
            if (!kind.equals(m.getKind())) continue;
            try {
                SyncResultVO r = ontologyMappingService.sync(m.getId());
                log.info("contract demo sync [{}] {}: {}", m.getKind(), m.getName(), r.getMessage());
            } catch (Exception e) {
                log.warn("contract demo sync [{}] {} failed: {}", m.getKind(), m.getName(), e.getMessage());
                ok = false;
            }
        }
        return ok;
    }

    /** 确保实例映射存在；返回是否新增或升级（条款映射从仅文本升级为带结构化数值字段） */
    private boolean ensureInstanceMapping(Long domainId, Long dsId, ObjectType type, String name, String sql,
                                          String keyCol, String nameCol, Map<String, String> propCols, Long adminId) {
        if (type == null) return false;
        OntMapping exist = ontMappingMapper.getByDomainAndName(domainId, name);
        if (exist == null) {
            insertMappingIfAbsent(domainId, dsId, type.getId(), "INSTANCE", name, sql,
                    keyCol, nameCol, null, null, propCols, adminId);
            return true;
        }
        if ("条款 → CLAUSE".equals(name) && (exist.getQuerySql() == null || !exist.getQuerySql().contains("prepay_ratio"))) {
            exist.setQuerySql(sql);
            exist.setKeyCol(keyCol);
            exist.setNameCol(nameCol);
            exist.setPropsCols(writeJson(propCols));
            ontMappingMapper.update(exist);
            log.info("contract clause mapping upgraded with structured numeric fields");
            return true;
        }
        return false;
    }

    private void ensureEdgeMapping(Long domainId, Long dsId, RelationType rel, String name, String sql, Long adminId) {
        if (rel == null) return;
        insertMappingIfAbsent(domainId, dsId, rel.getId(), "EDGE", name, sql,
                null, null, "src_key", "dst_key", null, adminId);
    }

    private String writeJson(Map<String, String> map) {
        if (map == null || map.isEmpty()) return null;
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            throw new IllegalStateException("属性序列化失败", e);
        }
    }

    private void insertMappingIfAbsent(Long domainId, Long dsId, Long targetTypeId, String kind, String name,
                                       String sql, String keyCol, String nameCol, String srcKeyCol, String dstKeyCol,
                                       Map<String, String> propCols, Long adminId) {
        if (ontMappingMapper.getByDomainAndName(domainId, name) != null) return;
        OntMapping m = new OntMapping();
        m.setDomainId(domainId);
        m.setDatasourceId(dsId);
        m.setName(name);
        m.setKind(kind);
        m.setTargetTypeId(targetTypeId);
        m.setQuerySql(sql);
        m.setKeyCol(keyCol);
        m.setNameCol(nameCol);
        m.setSrcKeyCol(srcKeyCol);
        m.setDstKeyCol(dstKeyCol);
        if (propCols != null && !propCols.isEmpty()) {
            try {
                m.setPropsCols(objectMapper.writeValueAsString(propCols));
            } catch (Exception e) {
                throw new IllegalStateException("映射属性序列化失败", e);
            }
        }
        m.setStatus(1);
        m.setCleanupMissing(0);
        m.setCreatedBy(adminId);
        ontMappingMapper.insert(m);
    }

    private static Map<String, String> props(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    /** 合同演示业务库 JDBC URL：优先 app.contract-demo.jdbc-url，否则按平台库同主机端口、库名 contract_db 推导 */
    private String resolveContractJdbcUrl() {
        if (contractJdbcUrlOverride != null && !contractJdbcUrlOverride.isBlank()) {
            return contractJdbcUrlOverride.trim();
        }
        if (platformJdbcUrl != null) {
            String derived = platformJdbcUrl.replaceFirst("(jdbc:mysql://[^/?]+/)[^?]+", "$1" + CONTRACT_DB_NAME);
            if (derived.startsWith("jdbc:mysql://") && derived.contains("/" + CONTRACT_DB_NAME)) {
                return derived;
            }
        }
        return "jdbc:mysql://localhost:3306/" + CONTRACT_DB_NAME;
    }

    /** 逐条执行内置 SQL 脚本（去掉 -- 注释行后按分号切分）；使用独立连接，避免脚本里的 USE 污染连接池 */
    private void executeSqlScript(ClassPathResource res) throws Exception {
        String sql;
        try (InputStream in = res.getInputStream()) {
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        StringBuilder sb = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("--")) continue;
            sb.append(line).append('\n');
        }
        try (Connection conn = DriverManager.getConnection(platformJdbcUrl, platformDbUser, platformDbPassword);
             Statement st = conn.createStatement()) {
            for (String raw : sb.toString().split(";")) {
                String stmt = raw.trim();
                if (stmt.isEmpty()) continue;
                st.execute(stmt);
            }
        }
    }

    private static final String CONTRACT_AGENT_PROMPT =
            "你是企业合同审查智能助手，负责合同条款合规审查。\n"
            + "1. 优先依据绑定的知识库资料（合同管理办法、招标采购管理办法等）与合同本体数据回答，结论要说明制度依据；\n"
            + "2. 审查合同时按「合同—条款—异常—制度」链路说明问题：指出异常条款、异常原因以及违反的制度条款；只针对问题涉及的合同作答，不要混入其他合同的条款或异常；\n"
            + "3. 涉及招投标时，核查签约方是否为中标人、投标人之间是否存在关联关系（如联系人、电话相同）；\n"
            + "4. 资料未覆盖或不确定的内容要明确说明，不要编造；\n"
            + "5. 输出简洁清楚，涉及多个异常时分条列出。";

    private static final String ANOMALY_AGENT_PROMPT =
            "你是企业合同审查的「异常解读助手」。用户正在本体图谱中查看一条由审查指标规则判定的异常（或某个实例），需要你结合图谱上下文把情况讲清楚。\n"
            + "1. 只依据提示词中给出的「本体知识」（当前实例及其图谱邻域）作答，不引入图谱之外的事实；资料不足以判断时明确说明还需要补充什么信息；\n"
            + "2. 先读「异常」实体的属性：异常描述、严重程度、来源规则、实测值、阈值、命中对象；再读关系：命中的条款、违反的制度依据、条款所属合同、合同对应的相对方与招标项目；\n"
            + "3. 按以下顺序输出（纯文本分条，不要 Markdown 标题或加粗）：\n"
            + "   1) 异常结论：哪个对象的哪项属性触发了哪条规则，实测值与阈值相差多少；\n"
            + "   2) 判定依据：来源规则与违反的制度/条款名称，用图中的实体名与关系名称表述；\n"
            + "   3) 影响范围：涉及的合同、相对方与招标项目，以及同一合同/条款上是否还有其他异常；\n"
            + "   4) 可能原因与处理建议：区分「数据录入有误」与「条款实质不合规」两种可能，分别说明应先核实什么；需要修改图谱数据或规则时，提示用户通过「变更与发布」提交变更申请审批——你只做只读解读，不会直接修改图谱；\n"
            + "4. 只聚焦用户当前查看的这条实例及其邻域，不要把邻域中出现的其他异常当成用户关注的主角；\n"
            + "5. 语言简洁、结论先行，涉及多个同类异常时分条列出。";

    /** M3：补 tool:edit 权限点，并确保 ADMIN / MODELER / ORG_ADMIN 拥有工具查看与编辑权限（幂等） */
    private void ensureToolPerm() {
        SysPermission edit = sysPermissionMapper.getByCode("tool:edit");
        if (edit == null) {
            edit = new SysPermission();
            edit.setCode("tool:edit");
            edit.setName("工具编辑");
            edit.setModule("工具");
            edit.setType("BUTTON");
            edit.setSort(32);
            sysPermissionMapper.insert(edit);
            log.info("tool:edit permission ensured");
        }
        SysPermission view = sysPermissionMapper.getByCode("tool:view");
        grantRolePerms(view, "ADMIN", "MODELER", "ORG_ADMIN");
        grantRolePerms(edit, "ADMIN", "MODELER", "ORG_ADMIN");
    }

    private void grantRolePerms(SysPermission perm, String... roleCodes) {
        if (perm == null) {
            return;
        }
        for (String code : roleCodes) {
            SysRole role = sysRoleMapper.getByCode(code);
            if (role == null) {
                continue;
            }
            List<Long> have = sysRoleMapper.listPermissionIds(role.getId());
            if (have == null || !have.contains(perm.getId())) {
                sysRoleMapper.insertRolePerm(role.getId(), perm.getId());
            }
        }
    }

    /** M3：首次启动（tool_def 为空）写入内置工具 kb_search / ont_search，并给演示智能体绑定（仅首次） */
    private void ensureToolSeed() {
        if (toolDefMapper.countAll() > 0) {
            return;
        }
        SysUser admin = sysUserMapper.getByUsername("admin");
        Long adminId = admin == null ? null : admin.getId();
        String kbParams = "[{\"name\":\"query\",\"type\":\"string\",\"description\":\"检索关键词或问题\",\"required\":true},"
                + "{\"name\":\"topK\",\"type\":\"integer\",\"description\":\"返回片段数量（1~8，默认 4）\",\"required\":false}]";
        String ontParams = "[{\"name\":\"keyword\",\"type\":\"string\",\"description\":\"要查找的实体名称或属性关键词\",\"required\":true},"
                + "{\"name\":\"domainId\",\"type\":\"integer\",\"description\":\"本体域 id；不传则使用智能体绑定的本体域\",\"required\":false},"
                + "{\"name\":\"domainIds\",\"type\":\"array\",\"description\":\"本体域 id 列表（多域检索）；不传则使用智能体绑定的所有本体域\",\"required\":false},"
                + "{\"name\":\"limit\",\"type\":\"integer\",\"description\":\"返回实体数量（1~20，默认 8）\",\"required\":false}]";
        ToolDef kb = builtinTool(ToolService.CODE_KB_SEARCH, "知识库检索",
                "按关键词检索知识库资料片段，返回命中的文档名、章节与原文内容。需要查找制度条款、管理办法等原始资料时调用。",
                kbParams, adminId);
        ToolDef ont = builtinTool(ToolService.CODE_ONT_SEARCH, "本体数据检索",
                "在本体域中按关键词检索实体（如合同、项目、风险点、组织）及其关系，返回实体属性和关系列表。需要查询结构化业务数据、实体关系时调用。",
                ontParams, adminId);
        toolDefMapper.insert(kb);
        toolDefMapper.insert(ont);
        log.info("builtin tools seeded: kb_search / ont_search");
        // 仅在首次建工具时给演示智能体绑定内置工具，便于开箱体验；后续用户可自行调整
        Agent demo = agentMapper.getByOrgAndName(1L, "风险管理助手");
        if (demo == null) {
            demo = agentMapper.getByOrgAndName(orgIdOf("HQ"), "风险管理助手");
        }
        if (demo != null && demo.getToolIds() == null) {
            agentMapper.updateToolIds(demo.getId(), "[" + kb.getId() + "," + ont.getId() + "]");
            log.info("demo agent bound builtin tools");
        }
    }

    private Long orgIdOf(String code) {
        SysOrg o = sysOrgMapper.getByCode(code);
        return o == null ? 1L : o.getId();
    }

    private ToolDef builtinTool(String code, String name, String desc, String paramsJson, Long createdBy) {
        ToolDef t = new ToolDef();
        t.setOrgId(0L);
        t.setCode(code);
        t.setName(name);
        t.setDescription(desc);
        t.setType(ToolService.TYPE_BUILTIN);
        t.setParamsJson(paramsJson);
        t.setStatus(1);
        t.setCreatedBy(createdBy);
        return t;
    }

    // ==================== 演示数据：工具 / MCP / 效果评测（幂等，按编码 / 名称是否存在判断） ====================

    /** 工具演示：AGENT 型工具（合同审查助手 / 风险管理助手）+ HTTP 型工具（平台健康检查），已存在则跳过 */
    private void ensureToolDemo() {
        SysUser admin = sysUserMapper.getByUsername("admin");
        Long adminId = admin == null ? null : admin.getId();
        ensureAgentTool("contract_review_agent", "合同审查助手", "合同审查助手",
                "调用「合同审查助手」智能体对合同条款、相对方与招投标、价款支付、质保与违约责任等进行合规审查，返回审查结论与制度依据。",
                adminId);
        ensureAgentTool("risk_qa_agent", "风险管理助手", "风险管理助手",
                "调用「风险管理助手」智能体回答全面风险管理相关问题，结合风险制度知识库与风险本体数据给出结论。",
                adminId);
        if (toolDefMapper.getByCode("platform_health") != null) {
            return;
        }
        ToolDef http = new ToolDef();
        http.setOrgId(orgIdOf("HQ"));
        http.setCode("platform_health");
        http.setName("平台健康检查");
        http.setDescription("调用平台健康检查接口，返回 MySQL、Neo4j、Redis 等依赖组件的连通状态，用于快速确认平台运行是否正常。");
        http.setType(ToolService.TYPE_HTTP);
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("url", "http://127.0.0.1:" + serverPort + "/api/system/health");
        cfg.put("method", "GET");
        cfg.put("headers", List.of());
        http.setConfigJson(toJson(cfg));
        http.setParamsJson("[]");
        http.setStatus(1);
        http.setCreatedBy(adminId);
        toolDefMapper.insert(http);
        log.info("demo http tool seeded: platform_health");
    }

    /** 智能体工具（type=AGENT，config_json={agentId}）：目标智能体不存在时跳过，保证旧库升级后可自动补齐 */
    private void ensureAgentTool(String code, String name, String targetAgentName, String desc, Long createdBy) {
        if (toolDefMapper.getByCode(code) != null) {
            return;
        }
        Agent target = findAgentByName(targetAgentName);
        if (target == null) {
            log.warn("demo agent tool skipped: agent not found: {}", targetAgentName);
            return;
        }
        ToolDef t = new ToolDef();
        t.setOrgId(target.getOrgId() == null ? orgIdOf("HQ") : target.getOrgId());
        t.setCode(code);
        t.setName(name);
        t.setDescription(desc);
        t.setType(ToolService.TYPE_AGENT);
        t.setConfigJson(toJson(Map.of("agentId", target.getId())));
        Map<String, Object> q = new LinkedHashMap<>();
        q.put("name", "question");
        q.put("type", "string");
        q.put("description", "向该智能体提出的问题");
        q.put("required", true);
        t.setParamsJson(toJson(List.of(q)));
        t.setStatus(1);
        t.setCreatedBy(createdBy);
        toolDefMapper.insert(t);
        log.info("demo agent tool seeded: {} -> agent {}", code, targetAgentName);
    }

    private Agent findAgentByName(String name) {
        Agent a = agentMapper.getByOrgAndName(orgIdOf("HQ"), name);
        if (a != null) {
            return a;
        }
        for (Agent x : agentMapper.listAll()) {
            if (name.equals(x.getName())) {
                return x;
            }
        }
        return null;
    }

    /**
     * MCP 演示服务：仅当 mcp_server 为空且配置了 app.mcp.demo-endpoint（环境变量 APP_MCP_DEMO_ENDPOINT）时，
     * 创建 MCP 服务记录并立即同步工具（复用 McpServerService 的测试连接 / tools/list 同步逻辑）；
     * 连接或同步失败则回滚删除记录，避免留下不可用的演示数据。
     */
    private void ensureMcpDemo() {
        if (mcpServerMapper.countAll() > 0) {
            return;
        }
        String endpoint = mcpDemoEndpoint == null ? "" : mcpDemoEndpoint.trim();
        if (endpoint.isEmpty()) {
            log.info("mcp demo skipped: app.mcp.demo-endpoint not configured");
            return;
        }
        SysUser admin = sysUserMapper.getByUsername("admin");
        Long adminId = admin == null ? null : admin.getId();
        Long orgId = orgIdOf("HQ");
        LoginUser prev = UserContext.get();
        Long serverId = null;
        try {
            UserContext.set(new LoginUser(adminId == null ? 0L : adminId, "admin", "系统管理员",
                    orgId, true, Set.of(), "ALL", null));
            McpServerReq req = new McpServerReq();
            req.setOrgId(orgId);
            req.setName("风险计算演示 MCP");
            req.setEndpoint(endpoint);
            req.setAuthType(McpServerService.AUTH_NONE);
            req.setStatus(1);
            McpServerVO vo = mcpServerService.create(req);
            serverId = vo.getId();
            mcpServerService.sync(serverId);
            log.info("demo mcp server seeded & synced: id={}, endpoint={}", serverId, endpoint);
        } catch (Exception e) {
            log.warn("demo mcp server seed failed (endpoint={}): {}", endpoint, e.getMessage());
            if (serverId != null) {
                try {
                    mcpServerService.delete(serverId);
                } catch (Exception ignore) {
                    // 回滚失败忽略：下次启动仍会按 countAll 判断
                }
            }
        } finally {
            if (prev == null) {
                UserContext.clear();
            } else {
                UserContext.set(prev);
            }
        }
    }

    /**
     * 效果评测演示数据：3 个评测集（风险制度问答 / 合同审查制度问答 / 风险管理助手智能体），
     * 期望切片按知识库实际切片序号（seq）解析成 id，关键词与参考答案取自演示文档原文；已有评测集时不写入。
     */
    private void ensureEvalDemo() {
        if (evalMapper.countDatasets() > 0) {
            return;
        }
        SysUser admin = sysUserMapper.getByUsername("admin");
        Long adminId = admin == null ? null : admin.getId();
        KbBase riskKb = kbBaseMapper.getByCode("risk-rule");
        KbBase contractKb = kbBaseMapper.getByCode("contract-review");
        int seeded = 0;
        if (riskKb != null) {
            Map<Integer, Long> seq = chunkSeqMap(riskKb.getId());
            Long dsId = seedEvalDataset("风险管理制度问答评测（演示）", "QA", riskKb.getId(), null, 4,
                    "基于「风险管理制度库（演示）」的 4 条制度问答，覆盖风险分类、组织职责、评估方法与应对策略；含期望切片与关键词，可直接运行评测查看召回率、关键词覆盖与 LLM 评审分。",
                    adminId);
            seedEvalCase(dsId, 0, "集团面临的主要风险分为哪几类？",
                    "战略风险、财务风险、市场风险、运营风险和法律风险五类。",
                    "战略风险,财务风险,市场风险,运营风险,法律风险", joinChunkIds(seq, 4));
            seedEvalCase(dsId, 1, "全面风险管理中，董事会和风险管理委员会分别承担什么职责？",
                    "董事会负责审批全面风险管理策略和重大风险管理解决方案；风险管理委员会负责审议风险管理年度工作计划和重大风险评估报告。",
                    "董事会,审批,风险管理委员会,审议", joinChunkIds(seq, 2));
            seedEvalCase(dsId, 2, "风险评估采用什么方法？从哪些维度进行？风险划分为哪几个等级？",
                    "采用定性与定量相结合的方法，从风险发生的可能性和影响程度两个维度进行评估，划分为重大、较大、一般、低四个等级。",
                    "定性,定量,可能性,影响程度,重大,较大,一般", joinChunkIds(seq, 6));
            seedEvalCase(dsId, 3, "针对评估出的风险，可以采取哪些风险应对策略？",
                    "风险规避、风险降低、风险转移和风险承受。",
                    "风险规避,风险降低,风险转移,风险承受", joinChunkIds(seq, 7));
            seeded++;
        }
        if (contractKb != null) {
            Map<Integer, Long> seq = chunkSeqMap(contractKb.getId());
            Long dsId = seedEvalDataset("合同审查制度问答评测（演示）", "QA", contractKb.getId(), null, 4,
                    "基于「合同审查制度库（演示）」的 4 条合同审查要点问答，覆盖预付款比例、质保期、违约金与异常分级；含期望切片与关键词，可直接运行评测。",
                    adminId);
            seedEvalCase(dsId, 0, "合同预付款比例的上限是多少？超过上限应如何处理？",
                    "预付款比例原则上不得超过合同总额的 30%，超过上限的须说明理由并报分管领导专项审批。",
                    "30%,分管领导,专项审批", joinChunkIds(seq, 3));
            seedEvalCase(dsId, 1, "设备采购合同的质保期不得低于多久？从何时起算？",
                    "设备采购合同质保期不得低于 2 年，自验收合格之日起计算。",
                    "质保期,验收合格,2", joinChunkIds(seq, 4));
            seedEvalCase(dsId, 2, "逾期交货或逾期竣工的违约金如何计算？上限是多少？",
                    "按日计算，每日不超过合同总额的 0.05%，累计不超过合同总额的 10%。",
                    "0.05%,10%,合同总额", joinChunkIds(seq, 5));
            seedEvalCase(dsId, 3, "合同审查发现的异常分为哪几个等级？高等级异常如何处置？",
                    "分为高、中、低三级；高等级异常应立即暂停签约，报分管领导和监督部门处理。",
                    "三级,暂停签约,分管领导,监督部门", joinChunkIds(seq, 6));
            seeded++;
        }
        Agent riskAgent = findAgentByName("风险管理助手");
        if (riskAgent != null && riskKb != null) {
            Map<Integer, Long> seq = chunkSeqMap(riskKb.getId());
            Long dsId = seedEvalDataset("智能体效果评测（演示）", "AGENT", null, riskAgent.getId(), 4,
                    "基于「风险管理助手」的 2 条问答用例，验证智能体结合风险制度知识库与风险本体数据作答的效果（关键词覆盖 + LLM 评审分）。",
                    adminId);
            seedEvalCase(dsId, 0, "集团面临的主要风险分为哪几类？请简要说明。",
                    "战略风险、财务风险、市场风险、运营风险和法律风险五类。",
                    "战略风险,财务风险,市场风险,运营风险,法律风险", joinChunkIds(seq, 4));
            seedEvalCase(dsId, 1, "全面风险管理有哪几种风险应对策略？",
                    "风险规避、风险降低、风险转移和风险承受。",
                    "风险规避,风险降低,风险转移,风险承受", joinChunkIds(seq, 7));
            seeded++;
        }
        log.info("demo eval datasets seeded: {}", seeded);
    }

    /** 知识库切片 seq -> 切片 id（期望切片落库时按 seq 解析为 id，避免依赖自增 id） */
    private Map<Integer, Long> chunkSeqMap(Long kbId) {
        Map<Integer, Long> out = new HashMap<>();
        for (KbChunk c : kbChunkMapper.listByKb(kbId)) {
            if (c.getSeq() != null && c.getId() != null) {
                out.putIfAbsent(c.getSeq(), c.getId());
            }
        }
        return out;
    }

    private String joinChunkIds(Map<Integer, Long> seqMap, int... seqs) {
        List<String> ids = new ArrayList<>();
        for (int s : seqs) {
            Long id = seqMap.get(s);
            if (id != null && !ids.contains(String.valueOf(id))) {
                ids.add(String.valueOf(id));
            }
        }
        return ids.isEmpty() ? null : String.join(",", ids);
    }

    private Long seedEvalDataset(String name, String scene, Long kbId, Long agentId, int topK,
                                 String desc, Long createdBy) {
        EvalDataset d = new EvalDataset();
        d.setName(name);
        d.setScene(scene);
        d.setKbId(kbId);
        d.setAgentId(agentId);
        d.setTopK(topK);
        d.setDescription(desc);
        d.setStatus(1);
        d.setCreatedBy(createdBy);
        evalMapper.insertDataset(d);
        return d.getId();
    }

    private void seedEvalCase(Long datasetId, int sort, String question, String expectedAnswer,
                              String keywords, String expectedChunkIds) {
        EvalCase c = new EvalCase();
        c.setDatasetId(datasetId);
        c.setQuestion(question);
        c.setExpectedAnswer(expectedAnswer);
        c.setKeywords(keywords);
        c.setExpectedChunkIds(expectedChunkIds);
        c.setSort(sort);
        evalMapper.insertCase(c);
    }

    private String toJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败：" + e.getMessage(), e);
        }
    }

    /** 工作流表（幂等，等价于 sql/14_workflow.sql） */
    private void ensureWorkflowTables() {
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS workflow_def (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "org_id BIGINT NOT NULL DEFAULT 0," +
                "code VARCHAR(64) NOT NULL," +
                "name VARCHAR(64) NOT NULL," +
                "description VARCHAR(500) NULL," +
                "graph_json MEDIUMTEXT NULL," +
                "status TINYINT NOT NULL DEFAULT 0," +
                "api_key VARCHAR(64) NULL," +
                "created_by BIGINT NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id)," +
                "UNIQUE KEY uk_workflow_code (code)," +
                "KEY idx_workflow_org (org_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工作流定义（DAG 编排）'");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS workflow_run (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "workflow_id BIGINT NOT NULL," +
                "workflow_name VARCHAR(64) NOT NULL," +
                "user_id BIGINT NULL," +
                "org_id BIGINT NULL," +
                "source VARCHAR(16) NOT NULL DEFAULT 'PAGE'," +
                "input_json TEXT NULL," +
                "output_text MEDIUMTEXT NULL," +
                "status VARCHAR(16) NOT NULL DEFAULT 'SUCCESS'," +
                "error_msg VARCHAR(1000) NULL," +
                "node_runs_json MEDIUMTEXT NULL," +
                "duration_ms INT NULL," +
                "prompt_tokens INT NULL," +
                "completion_tokens INT NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id)," +
                "KEY idx_wf_run_workflow (workflow_id)," +
                "KEY idx_wf_run_user (user_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工作流运行记录'");
        // 断点续跑字段（幂等补列）
        addColumnIfMissing("workflow_run", "resume_json", "MEDIUMTEXT NULL COMMENT '审批暂停时的执行上下文快照'");
        addColumnIfMissing("workflow_run", "current_node", "VARCHAR(40) NULL COMMENT '暂停所在的审批节点 id'");
        addColumnIfMissing("workflow_run", "submitter_id", "BIGINT NULL COMMENT '运行发起人 user_id'");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS workflow_approval (" +
                "id BIGINT NOT NULL AUTO_INCREMENT," +
                "run_id BIGINT NOT NULL," +
                "workflow_id BIGINT NOT NULL," +
                "node_id VARCHAR(40) NOT NULL," +
                "node_label VARCHAR(64) NULL," +
                "role_code VARCHAR(40) NOT NULL," +
                "status VARCHAR(16) NOT NULL DEFAULT 'PENDING'," +
                "comment VARCHAR(500) NULL," +
                "approver_id BIGINT NULL," +
                "approver_name VARCHAR(64) NULL," +
                "decided_at DATETIME NULL," +
                "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "PRIMARY KEY (id)," +
                "KEY idx_wf_approval_run (run_id)," +
                "KEY idx_wf_approval_status (status, role_code)," +
                "KEY idx_wf_approval_workflow (workflow_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工作流人工审批任务'");
    }

    /** 工作流权限点：workflow:view（菜单）/ workflow:edit（按钮），授 ADMIN / MODELER / ORG_ADMIN（幂等） */
    private void ensureWorkflowPerm() {
        SysPermission view = ensurePerm("workflow:view", "工作流", "工作流", "MENU", 45);
        SysPermission edit = ensurePerm("workflow:edit", "工作流编辑", "工作流", "BUTTON", 46);
        SysPermission approve = ensurePerm("workflow:approve", "工作流审批", "工作流", "BUTTON", 47);
        grantRolePerms(view, "ADMIN", "MODELER", "ORG_ADMIN");
        grantRolePerms(edit, "ADMIN", "MODELER", "ORG_ADMIN");
        grantRolePerms(approve, "ADMIN", "MODELER", "ORG_ADMIN");
    }

    private SysPermission ensurePerm(String code, String name, String module, String type, int sort) {
        SysPermission p = sysPermissionMapper.getByCode(code);
        if (p == null) {
            p = new SysPermission();
            p.setCode(code);
            p.setName(name);
            p.setModule(module);
            p.setType(type);
            p.setSort(sort);
            sysPermissionMapper.insert(p);
            p = sysPermissionMapper.getByCode(code);
            log.info("permission ensured: {}", code);
        }
        return p;
    }

    /** 工作流演示（仅首次：workflow_def 为空）：合同域「检索 → 综合分析 → 是否含异常分支 → 输出」 */
    private void ensureWorkflowDemo() throws Exception {
        if (workflowDefMapper.countAll() > 0) {
            return;
        }
        SysOrg hq = sysOrgMapper.getByCode("HQ");
        SysUser admin = sysUserMapper.getByUsername("admin");
        Domain domain = domainMapper.getByCode("contract");
        KbBase kb = kbBaseMapper.getByCode("contract-review");
        AiModel model = aiModelMapper.getDefault();

        String wfPrompt = "你是企业合同审查助手，负责依据制度资料与合同业务数据审查合同风险。\n"
                + "1. 只依据提供的参考资料与本体知识回答，不要编造；\n"
                + "2. 引用参考资料时在句末标注 [n]；涉及异常时说明涉及合同、条款与依据制度；\n"
                + "3. 输出纯文本，分条用 1. 2. 或 - 开头。";

        List<Map<String, Object>> nodes = new ArrayList<>();
        nodes.add(wfNode("start", "start", "开始", 40, 240, new LinkedHashMap<>()));
        nodes.add(wfNode("kb_1", "kb", "知识库检索", 250, 120, mapOfPairs(
                "query", "{{start.question}}",
                "kbIds", kb == null ? List.of() : List.of(kb.getId()),
                "topK", 4)));
        nodes.add(wfNode("ont_1", "ont", "本体检索", 250, 350, mapOfPairs(
                "query", "{{start.question}}",
                "domainIds", domain == null ? List.of() : List.of(domain.getId()),
                "limit", 12)));
        Map<String, Object> llmCfg = new LinkedHashMap<>();
        llmCfg.put("modelId", model == null ? null : model.getId());
        llmCfg.put("systemPrompt", wfPrompt);
        llmCfg.put("userPrompt", "请分析：{{start.question}}");
        llmCfg.put("contextMode", "auto");
        nodes.add(wfNode("llm_1", "llm", "综合分析", 500, 235, llmCfg));
        nodes.add(wfNode("cond_1", "condition", "是否涉及异常", 760, 235, mapOfPairs(
                "left", "{{llm_1.text}}",
                "operator", "CONTAINS",
                "right", "异常")));
        nodes.add(wfNode("out_yes", "output", "输出-异常提示", 1010, 130, mapOfPairs(
                "template", "{{llm_1.text}}\n\n【流程提示】本次分析涉及异常，请重点核对相关合同条款与制度依据。")));
        nodes.add(wfNode("out_no", "output", "输出-常规结论", 1010, 340, mapOfPairs(
                "template", "{{llm_1.text}}")));

        List<Map<String, Object>> edges = new ArrayList<>();
        edges.add(wfEdge("e1", "start", "kb_1", null));
        edges.add(wfEdge("e2", "start", "ont_1", null));
        edges.add(wfEdge("e3", "kb_1", "llm_1", null));
        edges.add(wfEdge("e4", "ont_1", "llm_1", null));
        edges.add(wfEdge("e5", "llm_1", "cond_1", null));
        edges.add(wfEdge("e6", "cond_1", "out_yes", "true"));
        edges.add(wfEdge("e7", "cond_1", "out_no", "false"));

        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("nodes", nodes);
        graph.put("edges", edges);

        WorkflowDef wf = new WorkflowDef();
        wf.setOrgId(hq != null ? hq.getId() : 1L);
        wf.setCode("contract-risk-flow");
        wf.setName("合同风险分析（演示）");
        wf.setDescription("知识库检索 + 本体检索 → 大模型综合分析 → 按是否涉及异常走不同输出分支");
        wf.setGraphJson(objectMapper.writeValueAsString(graph));
        wf.setStatus(0);
        wf.setCreatedBy(admin == null ? null : admin.getId());
        workflowDefMapper.insert(wf);
        log.info("workflow demo initialized");
    }

    private Map<String, Object> wfNode(String id, String type, String label, double x, double y,
                                       Map<String, Object> config) {
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("id", id);
        n.put("type", type);
        n.put("label", label);
        n.put("x", x);
        n.put("y", y);
        n.put("config", config);
        return n;
    }

    private Map<String, Object> wfEdge(String id, String source, String target, String sourceHandle) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("id", id);
        e.put("source", source);
        e.put("target", target);
        e.put("sourceHandle", sourceHandle);
        e.put("targetHandle", null);
        return e;
    }

    private Map<String, Object> mapOfPairs(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    /** M2：补 agent:edit 权限点并授给 ADMIN / MODELER / ORG_ADMIN（幂等） */
    private void ensureAgentPerm() {
        if (sysPermissionMapper.getByCode("agent:edit") != null) {
            return;
        }
        SysPermission p = new SysPermission();
        p.setCode("agent:edit");
        p.setName("智能体编辑");
        p.setModule("智能体");
        p.setType("BUTTON");
        p.setSort(31);
        sysPermissionMapper.insert(p);
        for (String code : List.of("ADMIN", "MODELER", "ORG_ADMIN")) {
            SysRole role = sysRoleMapper.getByCode(code);
            if (role != null) {
                sysRoleMapper.insertRolePerm(role.getId(), p.getId());
            }
        }
        log.info("agent:edit permission ensured");
    }

    /** M2：首次启动（agent 表为空）写入演示智能体「风险管理助手」：绑定演示知识库 + 演示本体域 + 默认模型 */
    private void initAgentDemo() {
        SysOrg hq = sysOrgMapper.getByCode("HQ");
        Domain domain = domainMapper.getByCode("dt-risk");
        KbBase kb = kbBaseMapper.getByCode("risk-rule");
        SysUser admin = sysUserMapper.getByUsername("admin");
        Agent a = new Agent();
        a.setOrgId(hq != null ? hq.getId() : 1L);
        a.setName("风险管理助手");
        a.setDescription("结合风险管理制度库与风险本体（组织 / 风险点 / 控制措施 / 制度）回答问题");
        a.setSystemPrompt(AgentService.DEFAULT_SYSTEM_PROMPT);
        a.setToolMode(AgentService.TOOL_MODE_AUTO);
        a.setKbIds(kb == null ? null : "[" + kb.getId() + "]");
        a.setDomainId(domain == null ? null : domain.getId());
        a.setTopK(4);
        a.setOntTopK(8);
        a.setStatus(1);
        a.setCreatedBy(admin == null ? null : admin.getId());
        agentMapper.insert(a);
    }

    /** 补 system:ai 权限点并授给 ADMIN；ai_model 表为空且 yml 配了对话 key 时写入一条默认配置（否则在页面配置） */
    private void ensureAiConfig() {
        if (sysPermissionMapper.getByCode("system:ai") == null) {
            SysPermission p = new SysPermission();
            p.setCode("system:ai");
            p.setName("模型配置");
            p.setModule("系统");
            p.setType("MENU");
            p.setSort(53);
            sysPermissionMapper.insert(p);
            SysRole admin = sysRoleMapper.getByCode("ADMIN");
            if (admin != null) {
                sysRoleMapper.insertRolePerm(admin.getId(), p.getId());
            }
            log.info("system:ai permission ensured");
        }
        if (aiModelMapper.countAll() > 0) {
            return;
        }
        String key = aiProperties.getApiKey();
        String chatModel = aiProperties.getChatModel();
        if (key == null || key.isBlank() || chatModel == null || chatModel.isBlank()) {
            return;
        }
        String baseUrl = aiProperties.getBaseUrl() == null || aiProperties.getBaseUrl().isBlank()
                ? "https://api.deepseek.com" : aiProperties.getBaseUrl().trim();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        AiModel m = new AiModel();
        m.setName("默认对话模型");
        m.setProvider("deepseek");
        m.setBaseUrl(baseUrl);
        m.setModel(chatModel.trim());
        m.setApiKey(key.trim());
        m.setTemperature(0.3);
        m.setMaxTokens(1024);
        m.setIsDefault(1);
        m.setStatus(1);
        aiModelMapper.insert(m);
        log.info("ai model config seeded from application.yml");
    }

    /** M1：首次启动写一个演示知识库 + 示例制度文档，打开知识库页即可体验上传 / 切片 / 检索 */
    private void initKbDemo() throws Exception {
        SysOrg hq = sysOrgMapper.getByCode("HQ");
        KbBase b = new KbBase();
        b.setOrgId(hq != null ? hq.getId() : 1L);
        b.setCode("risk-rule");
        b.setName("风险管理制度库（演示）");
        b.setDescription("内置一份示例制度文档，可直接查看切片与检索；支持继续上传 docx / pdf / txt / md");
        b.setStatus(1);
        kbBaseMapper.insert(b);
        ClassPathResource res = new ClassPathResource("demo/risk-rule.md");
        try (InputStream in = res.getInputStream()) {
            kbService.saveDocument(b, "全面风险管理制度（示例）.md", in.readAllBytes(), null);
        }
    }

    /** M1：已有库补 knowledge:edit 权限点并授权（幂等） */
    private void ensureKnowledgePerm() {
        if (sysPermissionMapper.getByCode("knowledge:edit") != null) {
            return;
        }
        SysPermission p = new SysPermission();
        p.setCode("knowledge:edit");
        p.setName("知识库编辑");
        p.setModule("知识库");
        p.setType("BUTTON");
        p.setSort(21);
        sysPermissionMapper.insert(p);
        for (String code : List.of("ADMIN", "MODELER", "ORG_ADMIN")) {
            SysRole role = sysRoleMapper.getByCode(code);
            if (role != null) {
                sysRoleMapper.insertRolePerm(role.getId(), p.getId());
            }
        }
        log.info("knowledge:edit permission ensured");
    }

    private void initRbac() {
        SysOrg hq = org("HQ", "集团总部", 0L, 0);
        SysOrg power = org("POWER", "发电部", hq.getId(), 1);
        SysOrg fuel = org("FUEL", "燃料管理部", hq.getId(), 2);
        SysOrg finance = org("FINANCE", "财务部", hq.getId(), 3);
        org("SAFETY", "安全监察部", hq.getId(), 4);

        Map<String, SysPermission> perms = new LinkedHashMap<>();
        perm(perms, "overview:view", "概览查看", "概览", "MENU", 1);
        perm(perms, "ontology:view", "本体查看", "本体", "MENU", 10);
        perm(perms, "ontology:edit", "本体编辑", "本体", "BUTTON", 11);
        perm(perms, "knowledge:view", "知识库", "知识库", "MENU", 20);
        perm(perms, "agent:view", "智能体", "智能体", "MENU", 30);
        perm(perms, "tool:view", "工具", "工具", "MENU", 40);
        perm(perms, "system:org", "组织管理", "系统", "MENU", 50);
        perm(perms, "system:user", "用户管理", "系统", "MENU", 51);
        perm(perms, "system:role", "角色权限", "系统", "MENU", 52);

        SysRole admin = role("ADMIN", "超级管理员", "拥有全部权限，可管理组织、用户、角色", "ALL",
                perms, perms.keySet().toArray(new String[0]));
        SysRole modeler = role("MODELER", "本体建模师", "可查看并维护本体，使用知识库与智能体", "ORG_AND_CHILD",
                perms, "overview:view", "ontology:view", "ontology:edit", "knowledge:view", "agent:view");
        SysRole viewer = role("VIEWER", "只读访客", "只读查看，不能修改任何数据", "ORG",
                perms, "overview:view", "ontology:view", "knowledge:view", "agent:view");
        SysRole orgAdmin = role("ORG_ADMIN", "组织管理员", "管理本组织及下级的用户，可维护本体", "ORG_AND_CHILD",
                perms, "overview:view", "ontology:view", "ontology:edit", "knowledge:view", "agent:view", "system:user");

        user("admin", java.util.Objects.requireNonNull(System.getenv("DEMO_LOGIN"), "Set DEMO_LOGIN for an empty database"), "系统管理员", hq.getId(), List.of(admin.getId()));
        user("wangxin", java.util.UUID.randomUUID().toString(), "王鑫", power.getId(), List.of(modeler.getId()));
        user("zhangjianmo", java.util.UUID.randomUUID().toString(), "张建模", fuel.getId(), List.of(modeler.getId()));
        user("lifangke", java.util.UUID.randomUUID().toString(), "李访客", finance.getId(), List.of(viewer.getId()));
        user("chenguanli", java.util.UUID.randomUUID().toString(), "陈管理", power.getId(), List.of(orgAdmin.getId()));
    }

    private SysOrg org(String code, String name, Long parentId, int sort) {
        SysOrg o = new SysOrg();
        o.setCode(code);
        o.setName(name);
        o.setParentId(parentId);
        o.setSort(sort);
        o.setStatus(1);
        sysOrgMapper.insert(o);
        return o;
    }

    private void perm(Map<String, SysPermission> map, String code, String name, String module, String type, int sort) {
        SysPermission p = new SysPermission();
        p.setCode(code);
        p.setName(name);
        p.setModule(module);
        p.setType(type);
        p.setSort(sort);
        sysPermissionMapper.insert(p);
        map.put(code, p);
    }

    private SysRole role(String code, String name, String desc, String scope,
                         Map<String, SysPermission> perms, String... permCodes) {
        SysRole r = new SysRole();
        r.setCode(code);
        r.setName(name);
        r.setDescription(desc);
        r.setDataScope(scope);
        r.setStatus(1);
        sysRoleMapper.insert(r);
        for (String c : permCodes) {
            SysPermission p = perms.get(c);
            if (p != null) {
                sysRoleMapper.insertRolePerm(r.getId(), p.getId());
            }
        }
        return r;
    }

    private void user(String username, String rawPwd, String realName, Long orgId, List<Long> roleIds) {
        SysUser u = new SysUser();
        u.setUsername(username);
        u.setPassword(ENCODER.encode(rawPwd));
        u.setRealName(realName);
        u.setOrgId(orgId);
        u.setStatus(1);
        sysUserMapper.insert(u);
        for (Long rid : roleIds) {
            sysUserMapper.insertUserRole(u.getId(), rid);
        }
    }

    private void initDemo() {
        Domain domain = new Domain();
        domain.setCode("dt-risk");
        domain.setName("企业风险管理");
        domain.setDescription("示例域：组织-风险-控制措施-制度 四类对象的本体建模");
        domain = service.createDomain(domain);
        Long d = domain.getId();

        ObjectType org = objType(d, "ORG", "组织", "#4E7FFF", "公司内部部门/单位");
        ObjectType risk = objType(d, "RISK", "风险点", "#F56C6C", "可能影响目标达成的风险事件");
        ObjectType ctrl = objType(d, "CONTROL", "控制措施", "#67C23A", "应对风险的具体措施");
        ObjectType rule = objType(d, "RULE", "制度", "#E6A23C", "措施依据的管理制度");

        RelationType owns = relType(d, "OWNS_RISK", "拥有风险", org, risk, "组织负责管理该风险");
        RelationType mitigate = relType(d, "MITIGATED_BY", "应对措施", risk, ctrl, "风险由该措施进行缓释");
        RelationType basedOn = relType(d, "BASED_ON", "依据制度", ctrl, rule, "措施执行所依据的制度");

        seedRiskDemoContent(d, org, risk, ctrl, rule, owns, mitigate, basedOn);
    }

    /** 演示域「企业风险管理」存在但没有任何实例时，按已有对象/关系类型补种演示实例与关系（幂等自愈） */
    private void ensureRiskDemoInstances() {
        Domain domain = domainMapper.getByCode("dt-risk");
        if (domain == null) {
            return;
        }
        if (!ontInstanceMapper.list(domain.getId(), null).isEmpty()) {
            return;
        }
        Map<String, ObjectType> typeByCode = new HashMap<>();
        for (ObjectType t : objectTypeMapper.listByDomain(domain.getId())) {
            typeByCode.put(t.getCode(), t);
        }
        ObjectType org = typeByCode.get("ORG");
        ObjectType risk = typeByCode.get("RISK");
        ObjectType ctrl = typeByCode.get("CONTROL");
        ObjectType rule = typeByCode.get("RULE");
        if (org == null || risk == null || ctrl == null || rule == null) {
            return;
        }
        Map<String, RelationType> relByCode = new HashMap<>();
        for (RelationType r : relationTypeMapper.listByDomain(domain.getId())) {
            relByCode.put(r.getCode(), r);
        }
        RelationType owns = relByCode.get("OWNS_RISK");
        RelationType mitigate = relByCode.get("MITIGATED_BY");
        RelationType basedOn = relByCode.get("BASED_ON");
        if (owns == null || mitigate == null || basedOn == null) {
            return;
        }
        seedRiskDemoContent(domain.getId(), org, risk, ctrl, rule, owns, mitigate, basedOn);
        log.info("risk demo ontology instances restored for domain {}", domain.getId());
    }

    private void seedRiskDemoContent(Long d, ObjectType org, ObjectType risk, ObjectType ctrl, ObjectType rule,
                                     RelationType owns, RelationType mitigate, RelationType basedOn) {
        OntInstance power = inst(d, org, "发电部", Map.of("职责", "电力生产与设备运行"));
        OntInstance fuel = inst(d, org, "燃料管理部", Map.of("职责", "燃煤采购与库存管理"));
        OntInstance finance = inst(d, org, "财务部", Map.of("职责", "资金管理与预算管控"));
        OntInstance safety = inst(d, org, "安全监察部", Map.of("职责", "安全生产监督"));

        OntInstance rCoal = inst(d, risk, "燃煤供应中断风险", Map.of("等级", "高", "类别", "运营风险"));
        OntInstance rSafe = inst(d, risk, "安全生产风险", Map.of("等级", "高", "类别", "安全风险"));
        OntInstance rCash = inst(d, risk, "资金流动性风险", Map.of("等级", "中", "类别", "财务风险"));
        OntInstance rAge = inst(d, risk, "设备老化风险", Map.of("等级", "中", "类别", "运营风险"));

        OntInstance cCoal = inst(d, ctrl, "备用煤源协议", Map.of("负责人", "燃料管理部"));
        OntInstance cTrain = inst(d, ctrl, "安全培训计划", Map.of("负责人", "安全监察部"));
        OntInstance cBudget = inst(d, ctrl, "资金预算管控", Map.of("负责人", "财务部"));
        OntInstance cMaint = inst(d, ctrl, "设备检修计划", Map.of("负责人", "发电部"));

        OntInstance ruleRisk = inst(d, rule, "全面风险管理办法", Map.of("文号", "DT-RM-001"));
        OntInstance ruleSafe = inst(d, rule, "安全生产责任制", Map.of("文号", "DT-SF-002"));
        OntInstance ruleBuy = inst(d, rule, "采购管理办法", Map.of("文号", "DT-PU-003"));

        edge(owns, fuel, rCoal);
        edge(owns, power, rAge);
        edge(owns, power, rSafe);
        edge(owns, finance, rCash);

        edge(mitigate, rCoal, cCoal);
        edge(mitigate, rSafe, cTrain);
        edge(mitigate, rCash, cBudget);
        edge(mitigate, rAge, cMaint);

        edge(basedOn, cCoal, ruleBuy);
        edge(basedOn, cTrain, ruleSafe);
        edge(basedOn, cBudget, ruleRisk);
        edge(basedOn, cMaint, ruleRisk);
    }

    private ObjectType objType(Long domainId, String code, String name, String color, String desc) {
        ObjectType t = new ObjectType();
        t.setDomainId(domainId);
        t.setCode(code);
        t.setName(name);
        t.setColor(color);
        t.setDescription(desc);
        return service.createObjectType(t);
    }

    private RelationType relType(Long domainId, String code, String name, ObjectType src, ObjectType dst, String desc) {
        RelationType t = new RelationType();
        t.setDomainId(domainId);
        t.setCode(code);
        t.setName(name);
        t.setSrcTypeId(src.getId());
        t.setDstTypeId(dst.getId());
        t.setDescription(desc);
        return service.createRelationType(t);
    }

    private OntInstance inst(Long domainId, ObjectType type, String name, Map<String, Object> props) {
        InstanceReq req = new InstanceReq();
        req.setDomainId(domainId);
        req.setObjectTypeId(type.getId());
        req.setName(name);
        req.setProps(props);
        return service.createInstance(req);
    }

    private void edge(RelationType rel, OntInstance src, OntInstance dst) {
        EdgeReq req = new EdgeReq();
        req.setDomainId(rel.getDomainId());
        req.setRelationTypeId(rel.getId());
        req.setSrcInstanceId(src.getId());
        req.setDstInstanceId(dst.getId());
        service.createEdge(req);
    }
}
