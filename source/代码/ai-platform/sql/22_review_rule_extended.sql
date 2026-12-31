-- AI Platform · 审查规则扩展：文本比较 / 跨字段比较 / 修复目标字段与合规值
-- 库：ai_platform（MySQL 8）；可重复执行（已存在列时跳过）
-- 后端启动时 DataInitializer.ensureReviewRuleExtendedColumns 也会自动幂等补列，无需手动执行。
--
-- value_type：
--   NUMERIC     （默认，历史规则行为不变）field_key 与阈值 threshold/threshold2 比较
--   TEXT        field_key 与 text_value 做文本比较，operator 支持 EQ/NE/CONTAINS/NOT_CONTAINS/IN/EMPTY/NOT_EMPTY
--   CROSS_FIELD 同一实例 field_key 与 compare_field 做数值比较，operator 支持 GT/GTE/LT/LTE/EQ
-- fix_field：修复写入的属性名，默认 field_key；跨字段规则可指定改 compare_field
-- fix_value：文本规则的合规值；跨字段规则可覆盖推导出的边界值

USE ai_platform;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'review_rule' AND COLUMN_NAME = 'value_type');
SET @ddl := IF(@c = 0,
  'ALTER TABLE review_rule ADD COLUMN value_type VARCHAR(16) NOT NULL DEFAULT ''NUMERIC'' COMMENT ''比较类型：NUMERIC 数值 / TEXT 文本 / CROSS_FIELD 同实例跨字段'' AFTER field_key',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'review_rule' AND COLUMN_NAME = 'text_value');
SET @ddl := IF(@c = 0,
  'ALTER TABLE review_rule ADD COLUMN text_value VARCHAR(512) NULL COMMENT ''文本比较目标值（TEXT 用）'' AFTER threshold2',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'review_rule' AND COLUMN_NAME = 'compare_field');
SET @ddl := IF(@c = 0,
  'ALTER TABLE review_rule ADD COLUMN compare_field VARCHAR(128) NULL COMMENT ''跨字段比较的另一属性名（CROSS_FIELD 用）'' AFTER text_value',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'review_rule' AND COLUMN_NAME = 'fix_field');
SET @ddl := IF(@c = 0,
  'ALTER TABLE review_rule ADD COLUMN fix_field VARCHAR(128) NULL COMMENT ''修复写入的属性名，默认等于 field_key'' AFTER compare_field',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'review_rule' AND COLUMN_NAME = 'fix_value');
SET @ddl := IF(@c = 0,
  'ALTER TABLE review_rule ADD COLUMN fix_value VARCHAR(512) NULL COMMENT ''文本规则的合规值（TEXT 用，跨字段规则可覆盖边界值）'' AFTER fix_field',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 历史规则缺失 value_type 时按数值处理（防手工建表未带默认值的情况）
UPDATE review_rule SET value_type = 'NUMERIC' WHERE value_type IS NULL OR value_type = '';
