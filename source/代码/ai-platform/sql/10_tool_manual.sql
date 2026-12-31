-- =====================================================================
-- M3.1 工具人工引用：智能体工具调用方式 + 工具触发来源 + 用户消息引用快照
-- 可重复执行；执行：docker exec -i mysql-dev mysql -uroot -p123456 ai_platform < sql/10_tool_manual.sql
-- =====================================================================

-- 智能体工具调用方式：AUTO 模型自动决定是否调用（默认，兼容原有行为）/ MANUAL 人工在输入区引用工具
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent' AND COLUMN_NAME = 'tool_mode');
SET @sql := IF(@col = 0,
  'ALTER TABLE agent ADD COLUMN tool_mode VARCHAR(10) NOT NULL DEFAULT ''AUTO'' COMMENT ''工具调用方式：AUTO 自动 / MANUAL 人工引用'' AFTER tool_ids',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 工具调用日志触发来源：AUTO 模型自动调用 / MANUAL 人工引用（强制调用）/ TEST 页面测试调用
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tool_call_log' AND COLUMN_NAME = 'trigger_source');
SET @sql := IF(@col = 0,
  'ALTER TABLE tool_call_log ADD COLUMN trigger_source VARCHAR(10) NOT NULL DEFAULT ''AUTO'' COMMENT ''触发来源：AUTO 自动 / MANUAL 人工引用 / TEST 页面测试'' AFTER conversation_id',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 用户消息上的人工引用工具 id 数组 JSON，便于历史回看显示「引用了哪些工具」
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_message' AND COLUMN_NAME = 'ref_tool_ids');
SET @sql := IF(@col = 0,
  'ALTER TABLE agent_message ADD COLUMN ref_tool_ids VARCHAR(500) NULL COMMENT ''人工引用的工具 id 数组 JSON'' AFTER tool_calls_json',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 历史测试日志修正为 TEST 触发来源（仅首次执行时生效：默认值均为 AUTO，测试日志 agent_id 为空且会话为空）
UPDATE tool_call_log SET trigger_source = 'TEST'
WHERE trigger_source = 'AUTO' AND agent_id IS NULL AND conversation_id IS NULL;
