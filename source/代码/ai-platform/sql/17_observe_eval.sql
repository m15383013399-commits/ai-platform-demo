-- AI Platform · 运行追踪 + 效果评测
-- 库：ai_platform（MySQL 8）；可重复执行

USE ai_platform;

-- 一次请求一条追踪：场景 AGENT_CHAT / KB_QA / WORKFLOW_RUN / EVAL_CASE
CREATE TABLE IF NOT EXISTS trace_run (
  id                BIGINT       NOT NULL AUTO_INCREMENT,
  trace_id          VARCHAR(48)  NOT NULL COMMENT '全局追踪 id（UUID，贯穿 span）',
  scene             VARCHAR(24)  NOT NULL COMMENT '场景 AGENT_CHAT / KB_QA / WORKFLOW_RUN / EVAL_CASE',
  ref_id            BIGINT       NULL COMMENT '关联对象 id（agentId / kbId / workflowId / evalRunId）',
  ref_name          VARCHAR(128) NULL COMMENT '关联对象名称快照',
  question          TEXT         NULL COMMENT '用户问题（截断 500 字）',
  answer_preview    TEXT         NULL COMMENT '答案预览（截断 500 字）',
  status            VARCHAR(16)  NOT NULL DEFAULT 'OK' COMMENT 'OK / ERROR',
  error_msg         VARCHAR(1000) NULL,
  duration_ms       INT          NOT NULL DEFAULT 0,
  prompt_tokens     INT          NOT NULL DEFAULT 0,
  completion_tokens INT          NOT NULL DEFAULT 0,
  span_count        INT          NOT NULL DEFAULT 0,
  user_id           BIGINT       NULL,
  username          VARCHAR(64)  NULL,
  created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_trace_run_id (trace_id),
  KEY idx_trace_scene_time (scene, created_at),
  KEY idx_trace_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='运行追踪：一次请求一条';

-- 阶段 span：检索 / 本体 / 模型 / 工具 / 工作流节点；parent_span 支持嵌套
CREATE TABLE IF NOT EXISTS trace_span (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  trace_id      VARCHAR(48)  NOT NULL,
  span_id       VARCHAR(48)  NOT NULL,
  parent_span   VARCHAR(48)  NULL,
  kind          VARCHAR(24)  NOT NULL COMMENT 'ROOT/KB_SEARCH/ONT_RETRIEVE/LLM/TOOL/WORKFLOW_NODE',
  name          VARCHAR(128) NOT NULL COMMENT '阶段名称',
  status        VARCHAR(16)  NOT NULL DEFAULT 'OK' COMMENT 'OK / ERROR / SKIPPED',
  start_ms      INT          NOT NULL DEFAULT 0 COMMENT '相对 trace 起点的偏移毫秒',
  duration_ms   INT          NOT NULL DEFAULT 0,
  detail_json   TEXT         NULL COMMENT '阶段明细 JSON（命中数/tokens/工具参数等，已截断）',
  error_msg     VARCHAR(500) NULL,
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_trace_span (trace_id, span_id),
  KEY idx_span_trace (trace_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='运行追踪：阶段 span';

-- 评测集：一组用例 + 固定执行目标（知识库或智能体）
CREATE TABLE IF NOT EXISTS eval_dataset (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  name         VARCHAR(128) NOT NULL COMMENT '评测集名称',
  scene        VARCHAR(16)  NOT NULL COMMENT 'QA 知识库问答 / AGENT 智能体对话',
  kb_id        BIGINT       NULL COMMENT '场景 QA 时绑定的知识库',
  agent_id     BIGINT       NULL COMMENT '场景 AGENT 时绑定的智能体',
  top_k        INT          NOT NULL DEFAULT 4 COMMENT '每条用例检索 TopK（1~8）',
  description  VARCHAR(500) NULL,
  status       TINYINT      NOT NULL DEFAULT 1 COMMENT '0停用 1启用',
  created_by   BIGINT       NULL,
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_eval_ds_creator (created_by)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评测集';

-- 评测用例：问题 + 期望答案/关键词/应命中的切片 id
CREATE TABLE IF NOT EXISTS eval_case (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  dataset_id    BIGINT       NOT NULL,
  question      VARCHAR(2000) NOT NULL,
  expected_answer TEXT        NULL COMMENT '参考答案（用于语义/关键词对照，页面展示）',
  keywords      VARCHAR(1000) NULL COMMENT '期望关键词（逗号分隔；答案命中率指标）',
  expected_chunk_ids VARCHAR(500) NULL COMMENT '期望命中的切片 id（逗号分隔；召回@K 指标）',
  sort          INT          NOT NULL DEFAULT 0,
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_eval_case_ds (dataset_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评测用例';

-- 评测运行：一次批量运行一条，存汇总指标
CREATE TABLE IF NOT EXISTS eval_run (
  id                 BIGINT       NOT NULL AUTO_INCREMENT,
  dataset_id         BIGINT       NOT NULL,
  dataset_name       VARCHAR(128) NOT NULL COMMENT '评测集名称快照',
  scene              VARCHAR(16)  NOT NULL,
  status             VARCHAR(16)  NOT NULL DEFAULT 'RUNNING' COMMENT 'RUNNING / OK / ERROR',
  total_cases        INT          NOT NULL DEFAULT 0,
  success_cases      INT          NOT NULL DEFAULT 0,
  avg_keyword_coverage DECIMAL(6,4) NULL COMMENT '关键词覆盖率均值 0~1',
  citation_valid_rate  DECIMAL(6,4) NULL COMMENT '有引用用例的引用有效率 0~1',
  recall_at_k          DECIMAL(6,4) NULL COMMENT '标注了期望切片的用例召回率均值 0~1',
  no_answer_rate       DECIMAL(6,4) NULL COMMENT '未找到答案（model=none）比率 0~1',
  avg_duration_ms      INT          NULL,
  p95_duration_ms      INT          NULL,
  avg_prompt_tokens    INT          NULL,
  avg_completion_tokens INT         NULL,
  error_msg            VARCHAR(1000) NULL,
  user_id              BIGINT       NULL,
  username             VARCHAR(64)  NULL,
  started_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  finished_at          DATETIME     NULL,
  PRIMARY KEY (id),
  KEY idx_eval_run_ds (dataset_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评测运行记录（汇总指标）';

-- 评测结果：逐条用例结果
CREATE TABLE IF NOT EXISTS eval_result (
  id               BIGINT       NOT NULL AUTO_INCREMENT,
  run_id           BIGINT       NOT NULL,
  case_id          BIGINT       NOT NULL,
  question         VARCHAR(2000) NOT NULL,
  answer           MEDIUMTEXT   NULL,
  expected_answer  TEXT         NULL,
  model            VARCHAR(128) NULL,
  status           VARCHAR(16)  NOT NULL DEFAULT 'OK' COMMENT 'OK / ERROR',
  error_msg        VARCHAR(500) NULL,
  keyword_coverage DECIMAL(6,4) NULL,
  keywords_hit     VARCHAR(500) NULL COMMENT '命中的关键词',
  citation_valid   TINYINT      NULL COMMENT '1 引用有效 0 无效/越界（仅 QA 场景）',
  recall_at_k      DECIMAL(6,4) NULL COMMENT '期望切片命中率（标注了才有值）',
  hit_chunk_ids    VARCHAR(500) NULL COMMENT '命中的期望切片 id',
  duration_ms      INT          NOT NULL DEFAULT 0,
  prompt_tokens    INT          NOT NULL DEFAULT 0,
  completion_tokens INT         NOT NULL DEFAULT 0,
  trace_id         VARCHAR(48)  NULL COMMENT '关联追踪 id',
  created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_eval_result_run (run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评测运行结果明细';

-- 权限点：运行追踪查看（MENU）+ 效果评测查看/编辑
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('observe:view', '运行追踪', '运行追踪', 'MENU', 48);
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('eval:view', '效果评测', '效果评测', 'MENU', 49);
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('eval:edit', '评测编辑', '效果评测', 'BUTTON', 50);

INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p
  ON p.code IN ('observe:view', 'eval:view', 'eval:edit')
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');
