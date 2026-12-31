-- AI Platform · 工作流编排（workflow_def / workflow_run + 权限点）
-- 库：ai_platform（MySQL 8）；可重复执行

USE ai_platform;

-- 工作流定义：DAG 图（节点 + 连线）存 graph_json，状态 0草稿 / 1已发布 / 2已停用
CREATE TABLE IF NOT EXISTS workflow_def (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  org_id      BIGINT       NOT NULL DEFAULT 0 COMMENT '所属组织（数据范围过滤用）',
  code        VARCHAR(64)  NOT NULL COMMENT '工作流编码（全局唯一，开放 API 路径用）',
  name        VARCHAR(64)  NOT NULL COMMENT '工作流名称',
  description VARCHAR(500) NULL COMMENT '简介',
  graph_json  MEDIUMTEXT   NULL COMMENT 'DAG 图 JSON：{nodes:[{id,type,label,x,y,config}],edges:[{id,source,target,sourceHandle,targetHandle}]}',
  status      TINYINT      NOT NULL DEFAULT 0 COMMENT '0草稿 1已发布 2已停用',
  api_key     VARCHAR(64)  NULL COMMENT '开放 API 调用密钥（发布时生成，可重置）',
  created_by  BIGINT       NULL COMMENT '创建人 user_id',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_workflow_code (code),
  KEY idx_workflow_org (org_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工作流定义（DAG 编排）';

-- 工作流运行记录：每次试运行 / 开放 API 调用一条，含逐节点执行明细
CREATE TABLE IF NOT EXISTS workflow_run (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  workflow_id     BIGINT       NOT NULL COMMENT '工作流 id',
  workflow_name   VARCHAR(64)  NOT NULL COMMENT '工作流名称快照',
  user_id         BIGINT       NULL COMMENT '执行人 user_id（开放 API 为工作流创建人）',
  org_id          BIGINT       NULL COMMENT '所属组织',
  source          VARCHAR(16)  NOT NULL DEFAULT 'PAGE' COMMENT 'PAGE 页面试运行 / API 开放接口',
  input_json      TEXT         NULL COMMENT '输入 JSON：{question, inputs}',
  output_text     MEDIUMTEXT   NULL COMMENT '最终输出文本',
  status          VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS / ERROR',
  error_msg       VARCHAR(1000) NULL COMMENT '失败原因（含出错节点）',
  node_runs_json  MEDIUMTEXT   NULL COMMENT '逐节点执行明细 JSON 数组',
  duration_ms     INT          NULL COMMENT '总耗时（毫秒）',
  prompt_tokens   INT          NULL COMMENT '模型输入 tokens 合计',
  completion_tokens INT        NULL COMMENT '模型输出 tokens 合计',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_wf_run_workflow (workflow_id),
  KEY idx_wf_run_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工作流运行记录';

-- 权限点：工作流查看 / 编辑
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('workflow:view', '工作流', '工作流', 'MENU', 45);

INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('workflow:edit', '工作流编辑', '工作流', 'BUTTON', 46);

INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code IN ('workflow:view', 'workflow:edit')
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');
