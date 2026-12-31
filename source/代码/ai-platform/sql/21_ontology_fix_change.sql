-- AI Platform · 数据修复型变更单（P1 采纳智能体修复建议 → 变更草稿）
-- 库：ai_platform（MySQL 8）；可重复执行（已存在列时跳过）
-- 后端启动时 DataInitializer.ensureOntologyChangeTable 也会自动幂等补列，无需手动执行。

USE ai_platform;

-- change_type：SCHEMA 模型变更（默认，历史数据） / DATA_FIX 数据修复
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'change_type');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN change_type VARCHAR(16) NOT NULL DEFAULT ''SCHEMA'' COMMENT ''SCHEMA 模型变更 / DATA_FIX 数据修复'' AFTER status',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'source_type');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN source_type VARCHAR(16) NULL COMMENT ''来源类型：ANOMALY'' AFTER change_type',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'source_instance_id');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN source_instance_id BIGINT NULL COMMENT ''来源实例 id（异常）'' AFTER source_type',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'source_instance_name');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN source_instance_name VARCHAR(128) NULL COMMENT ''来源实例名称'' AFTER source_instance_id',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'source_snapshot_json');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN source_snapshot_json MEDIUMTEXT NULL COMMENT ''来源实例快照 JSON'' AFTER source_instance_name',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'fix_json');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN fix_json MEDIUMTEXT NULL COMMENT ''修复草稿内容 JSON：{fixes:[...]}'' AFTER source_snapshot_json',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'suggestion_text');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN suggestion_text MEDIUMTEXT NULL COMMENT ''智能体解读建议原文'' AFTER fix_json',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'agent_id');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN agent_id BIGINT NULL COMMENT ''生成建议的智能体'' AFTER suggestion_text',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'agent_name');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN agent_name VARCHAR(64) NULL AFTER agent_id',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_change' AND COLUMN_NAME = 'conversation_id');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_change ADD COLUMN conversation_id BIGINT NULL COMMENT ''关联智能体对话 id'' AFTER agent_name',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 说明：
-- 1. 数据修复草稿 status = DRAFT，role_code = ''，after_json 先占位 '{}'（未冻结），修复内容在 fix_json；
-- 2. 提交后 status = PENDING，after_json 冻结为修复内容快照，snapshot_sha256 记录其哈希；
-- 3. 审批通过后按 after_json 更新实例属性并重跑来源审查规则，不生成 ont_version；驳回/撤回不影响实例数据。
