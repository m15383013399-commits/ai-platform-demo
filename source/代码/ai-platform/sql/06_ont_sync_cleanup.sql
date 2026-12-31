-- AI Platform · 本体映射「源端删除清理」策略（增量，可重复执行）
-- ont_mapping.cleanup_missing：同步成功后清理「本次查询未返回、且由同步生成」的旧实例/边
--   （只删 external_key 非空的记录；手工创建的实例/边 external_key 为 NULL，不会被清理）
-- ont_sync_log.deleted_cnt：本次同步清理的条数

USE ai_platform;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_mapping' AND COLUMN_NAME = 'cleanup_missing');
SET @sql := IF(@exists = 0,
  'ALTER TABLE ont_mapping ADD COLUMN cleanup_missing TINYINT NOT NULL DEFAULT 0 COMMENT ''1=同步后清理源端已删除的同步记录（仅 external_key 非空）'' AFTER status',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_sync_log' AND COLUMN_NAME = 'deleted_cnt');
SET @sql := IF(@exists = 0,
  'ALTER TABLE ont_sync_log ADD COLUMN deleted_cnt INT NOT NULL DEFAULT 0 COMMENT ''清理条数'' AFTER skipped_cnt',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 归属字段：记录由哪个映射同步写入；清理只删「本映射写入」且 external_key 非空的记录
-- （手工创建 / 其它映射同步的旧记录都不受影响；早于本迁移的同步记录 mapping_id 为空，
--   下次同步命中时会补写归属，未命中不会被清理）
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_instance' AND COLUMN_NAME = 'mapping_id');
SET @sql := IF(@exists = 0,
  'ALTER TABLE ont_instance ADD COLUMN mapping_id BIGINT NULL COMMENT ''最近一次由哪个映射同步写入（手工为 NULL）''',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_edge' AND COLUMN_NAME = 'mapping_id');
SET @sql := IF(@exists = 0,
  'ALTER TABLE ont_edge ADD COLUMN mapping_id BIGINT NULL COMMENT ''最近一次由哪个映射同步写入（手工为 NULL）''',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
