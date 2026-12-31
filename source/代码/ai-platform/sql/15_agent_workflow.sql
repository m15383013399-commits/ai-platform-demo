-- AI Platform · 工作流型智能体（agent.workflow_id 增量列）
-- 库：ai_platform（MySQL 8）；可重复执行（已存在列时跳过）

USE ai_platform;

SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent' AND COLUMN_NAME = 'workflow_id'
);
SET @ddl := IF(@col_exists = 0,
  'ALTER TABLE agent ADD COLUMN workflow_id BIGINT NULL COMMENT ''绑定的工作流 id（工作流型智能体，非空时对话按工作流 DAG 执行）'' AFTER tool_mode',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
