-- AI Platform · 本体命名空间分层 + 本体版本快照
-- 库：ai_platform（MySQL 8）；可重复执行（已存在列/表时跳过）
--
-- P0-1 域分层：ont_domain 增加 parent_id / path / level / namespace_type
--   path 采用物化路径 '/1/7/12/'，子树查询用 path LIKE '/1/7/%'
--   namespace_type：ROOT(根/企业级) / SHARED(共享语义) / DOMAIN(业务域)
-- P0-2 本体版本：新增 ont_version（版本快照，schema_json + sha256）
--   ont_object_type / ont_relation_type 增加 version_id，NULL 表示「当前草稿版本」

USE ai_platform;

-- ============================================================
-- 一、ont_domain 分层字段
-- ============================================================
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_domain' AND COLUMN_NAME = 'parent_id');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_domain ADD COLUMN parent_id BIGINT NULL COMMENT ''父域 id；NULL 表示根节点'' AFTER description',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_domain' AND COLUMN_NAME = 'path');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_domain ADD COLUMN path VARCHAR(512) NOT NULL DEFAULT '''' COMMENT ''物化路径，如 /1/7/12/；子树查询用 path LIKE ''/1/7/%''' AFTER parent_id',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_domain' AND COLUMN_NAME = 'level');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_domain ADD COLUMN level INT NOT NULL DEFAULT 0 COMMENT ''层级深度，根为 0'' AFTER path',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_domain' AND COLUMN_NAME = 'namespace_type');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_domain ADD COLUMN namespace_type VARCHAR(16) NOT NULL DEFAULT ''DOMAIN'' COMMENT ''ROOT 根 / SHARED 共享语义 / DOMAIN 业务域'' AFTER level',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_domain' AND COLUMN_NAME = 'sort_no');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_domain ADD COLUMN sort_no INT NOT NULL DEFAULT 0 COMMENT ''同级排序号'' AFTER namespace_type',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 索引：path 前缀查询
SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_domain' AND INDEX_NAME = 'idx_domain_path');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_domain ADD INDEX idx_domain_path (path)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_domain' AND INDEX_NAME = 'idx_domain_parent');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_domain ADD INDEX idx_domain_parent (parent_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 历史数据回填：所有已有域视为根节点（path = /id/，level = 0）
UPDATE ont_domain
SET path = CONCAT('/', id, '/'), level = 0, parent_id = NULL
WHERE parent_id IS NULL AND (path IS NULL OR path = '' OR path NOT LIKE CONCAT('/%', id, '/%'));

-- 规范化：确保 path 首尾都有斜杠
UPDATE ont_domain
SET path = CONCAT('/', TRIM(BOTH '/' FROM path), '/')
WHERE path IS NOT NULL AND (path NOT LIKE '/%' OR path NOT LIKE '%/');

-- ============================================================
-- 二、本体版本表
-- ============================================================
CREATE TABLE IF NOT EXISTS ont_version (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  domain_id    BIGINT       NOT NULL COMMENT '所属本体域',
  version_no   INT          NOT NULL COMMENT '域内版本号，从 1 递增',
  version_label VARCHAR(64) NULL COMMENT '版本标签，如 V1 / 2026Q1',
  status       VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT 草稿 / PUBLISHED 已发布 / ARCHIVED 已归档',
  snapshot_json MEDIUMTEXT  NULL COMMENT '发布时的 schema 快照（对象类型 + 关系类型）',
  sha256       VARCHAR(64)  NULL COMMENT '快照内容哈希，用于校验版本一致性',
  type_count   INT          NOT NULL DEFAULT 0 COMMENT '快照中的对象类型数',
  relation_count INT        NOT NULL DEFAULT 0 COMMENT '快照中的关系类型数',
  change_note  VARCHAR(512) NULL COMMENT '变更说明',
  published_by BIGINT       NULL COMMENT '发布人 user_id',
  published_at DATETIME     NULL COMMENT '发布时间',
  created_by   BIGINT       NULL COMMENT '创建人 user_id',
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ont_version_domain_no (domain_id, version_no),
  KEY idx_ont_version_domain (domain_id),
  KEY idx_ont_version_status (domain_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体版本';

-- ============================================================
-- 三、类型表挂版本
-- ============================================================
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_object_type' AND COLUMN_NAME = 'version_id');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_object_type ADD COLUMN version_id BIGINT NOT NULL DEFAULT 0 COMMENT ''所属版本 id；0 表示当前草稿'' AFTER domain_id',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_relation_type' AND COLUMN_NAME = 'version_id');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_relation_type ADD COLUMN version_id BIGINT NOT NULL DEFAULT 0 COMMENT ''所属版本 id；0 表示当前草稿'' AFTER domain_id',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_object_type' AND INDEX_NAME = 'idx_ot_version');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_object_type ADD INDEX idx_ot_version (version_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 唯一键改为 (domain_id, version_id, code)：同一版本内 code 唯一，但草稿行与各版本行可并存
SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_object_type' AND INDEX_NAME = 'uk_ot_domain_code');
SET @ddl := IF(@c > 0,
  'ALTER TABLE ont_object_type DROP INDEX uk_ot_domain_code',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_object_type' AND INDEX_NAME = 'uk_ot_domain_version_code');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_object_type ADD UNIQUE KEY uk_ot_domain_version_code (domain_id, version_id, code)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_relation_type' AND INDEX_NAME = 'idx_rt_version');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_relation_type ADD INDEX idx_rt_version (version_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 关系类型同理
SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_relation_type' AND INDEX_NAME = 'uk_rt_domain_code');
SET @ddl := IF(@c > 0,
  'ALTER TABLE ont_relation_type DROP INDEX uk_rt_domain_code',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_relation_type' AND INDEX_NAME = 'uk_rt_domain_version_code');
SET @ddl := IF(@c = 0,
  'ALTER TABLE ont_relation_type ADD UNIQUE KEY uk_rt_domain_version_code (domain_id, version_id, code)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
