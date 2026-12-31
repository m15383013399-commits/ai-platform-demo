-- AI Platform · 智能体多本体域绑定（agent.domain_ids）
-- 库：ai_platform（MySQL 8）；可重复执行
-- 说明：后端启动时 DataInitializer 也会自动检查并补列（ensureAgentMultiDomainColumn），本脚本用于手工/初始化环境。

USE ai_platform;

SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent' AND COLUMN_NAME = 'domain_ids'
);

SET @ddl := IF(
  @col_exists = 0,
  'ALTER TABLE agent ADD COLUMN domain_ids JSON NULL COMMENT ''绑定的本体域 id 数组，如 [1,2]；domain_id 保留为第一个域'' AFTER domain_id',
  'SELECT 1'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 回填：旧的单域绑定转成数组；已有多域的不覆盖
UPDATE agent
SET domain_ids = JSON_ARRAY(domain_id)
WHERE domain_id IS NOT NULL AND domain_ids IS NULL;
