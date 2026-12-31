-- =====================================================================
-- AI Platform · P3 编排进阶：子工作流 / 智能体作为工具 / 会话摘要
-- 库：ai_platform（MySQL 8）；可重复执行；后端启动 DataInitializer 也会幂等补列
--   - subflow 节点、AGENT 工具：复用现有 workflow_def / tool_def.config_json，无 DDL
--   - 会话摘要：agent_conversation 增加 summary 列
-- 执行：docker exec -i mysql-dev mysql -uroot -p123456 ai_platform < sql/26_p3_orchestration.sql
-- =====================================================================

USE ai_platform;

-- 会话摘要：超过阈值轮次后压缩较早对话为摘要，只向模型提供「摘要 + 最近 N 轮」
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_conversation' AND COLUMN_NAME = 'summary');
SET @sql := IF(@col = 0,
  'ALTER TABLE agent_conversation ADD COLUMN summary MEDIUMTEXT NULL COMMENT ''长对话压缩摘要（较早消息）'' AFTER title',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_conversation' AND COLUMN_NAME = 'summary_msg_count');
SET @sql := IF(@col = 0,
  'ALTER TABLE agent_conversation ADD COLUMN summary_msg_count INT NOT NULL DEFAULT 0 COMMENT ''生成摘要时已覆盖的消息数'' AFTER summary',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
