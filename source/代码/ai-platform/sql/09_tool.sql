-- AI Platform · M3 工具（tool_def / tool_call_log + 智能体绑定工具）
-- 库：ai_platform（MySQL 8）；可重复执行

USE ai_platform;

-- 工具定义：内置工具（BUILTIN，代码实现，如知识库检索 / 本体检索）或 HTTP 接口工具（按配置调用外部 API）
CREATE TABLE IF NOT EXISTS tool_def (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  org_id      BIGINT       NOT NULL DEFAULT 0 COMMENT '所属组织（数据范围过滤用）',
  code        VARCHAR(64)  NOT NULL COMMENT '工具编码（模型 function name，全局唯一，字母开头仅字母数字下划线）',
  name        VARCHAR(64)  NOT NULL COMMENT '工具名称（页面展示）',
  description VARCHAR(500) NOT NULL COMMENT '工具说明（模型据此判断何时调用）',
  type        VARCHAR(16)  NOT NULL DEFAULT 'HTTP' COMMENT 'BUILTIN 内置 / HTTP 接口',
  config_json TEXT         NULL COMMENT 'HTTP 配置 JSON：{url, method, headers:[{name,value}]}',
  params_json TEXT         NULL COMMENT '参数定义 JSON 数组：[{name,type,description,required}]',
  status      TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  created_by  BIGINT       NULL COMMENT '创建人 user_id',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_tool_code (code),
  KEY idx_tool_org (org_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工具定义';

-- 工具调用日志：智能体对话中的工具调用与页面测试调用均记录
CREATE TABLE IF NOT EXISTS tool_call_log (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  tool_id         BIGINT       NOT NULL COMMENT '工具 id',
  tool_code       VARCHAR(64)  NOT NULL COMMENT '工具编码快照',
  tool_name       VARCHAR(64)  NOT NULL COMMENT '工具名称快照',
  agent_id        BIGINT       NULL COMMENT '来源智能体；NULL 表示页面测试调用',
  conversation_id BIGINT       NULL COMMENT '来源会话',
  user_id         BIGINT       NULL COMMENT '调用人 user_id',
  args_json       TEXT         NULL COMMENT '调用入参 JSON',
  result_text     MEDIUMTEXT   NULL COMMENT '调用结果文本（已截断）',
  status          VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS / ERROR',
  error_msg       VARCHAR(500) NULL COMMENT '失败原因',
  duration_ms     INT          NULL COMMENT '耗时（毫秒）',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_tcl_tool (tool_id),
  KEY idx_tcl_agent (agent_id),
  KEY idx_tcl_conv (conversation_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工具调用日志';

-- 智能体绑定工具 id 数组（增量列）
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent' AND COLUMN_NAME = 'tool_ids');
SET @sql := IF(@col = 0,
  'ALTER TABLE agent ADD COLUMN tool_ids JSON NULL COMMENT ''绑定的工具 id 数组，如 [1,2]'' AFTER ont_top_k',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 消息上的工具调用快照 JSON（增量列）
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_message' AND COLUMN_NAME = 'tool_calls_json');
SET @sql := IF(@col = 0,
  'ALTER TABLE agent_message ADD COLUMN tool_calls_json TEXT NULL COMMENT ''工具调用快照 JSON'' AFTER facts_json',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 权限点：工具编辑（新建 / 编辑 / 删除 / 测试调用）
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('tool:edit', '工具编辑', '工具', 'BUTTON', 32);

INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'tool:edit'
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');

-- 工具查看权限同步授予 ADMIN / MODELER / ORG_ADMIN（与 tool:edit 一致）
INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'tool:view'
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');
