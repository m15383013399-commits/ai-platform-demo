-- AI Platform · 本体数据源与 SQL 映射（A 方案：数据源 + 字段映射 + 手动/接口同步）
-- 库：ai_platform（MySQL 8）；可重复执行

USE ai_platform;

CREATE TABLE IF NOT EXISTS ont_datasource (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  code         VARCHAR(64)  NOT NULL COMMENT '数据源编码',
  name         VARCHAR(128) NOT NULL COMMENT '数据源名称',
  db_type      VARCHAR(32)  NOT NULL DEFAULT 'mysql' COMMENT '数据库类型，目前支持 mysql',
  jdbc_url     VARCHAR(512) NOT NULL COMMENT 'JDBC URL，如 jdbc:mysql://host:3306/db',
  username     VARCHAR(128) NOT NULL,
  password_enc VARCHAR(512) NULL COMMENT '密码密文（AES-GCM，接口不返回）',
  status       TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  created_by   BIGINT       NULL,
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ont_ds_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体数据源';

CREATE TABLE IF NOT EXISTS ont_mapping (
  id               BIGINT        NOT NULL AUTO_INCREMENT,
  domain_id        BIGINT        NOT NULL,
  datasource_id    BIGINT        NOT NULL,
  name             VARCHAR(128)  NOT NULL COMMENT '映射名称',
  kind             VARCHAR(16)   NOT NULL COMMENT 'INSTANCE / EDGE',
  target_type_id   BIGINT        NOT NULL COMMENT 'INSTANCE=对象类型id，EDGE=关系类型id',
  query_sql        TEXT          NOT NULL COMMENT '只读 SELECT 查询',
  key_col          VARCHAR(128)  NULL COMMENT 'INSTANCE：业务主键列（幂等键）',
  name_col         VARCHAR(128)  NULL COMMENT 'INSTANCE：实例名称列',
  src_key_col      VARCHAR(128)  NULL COMMENT 'EDGE：源实例业务主键列',
  dst_key_col      VARCHAR(128)  NULL COMMENT 'EDGE：目标实例业务主键列',
  props_cols       JSON          NULL COMMENT '属性映射 {"属性名":"列名"}',
  status           TINYINT       NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  cleanup_missing  TINYINT       NOT NULL DEFAULT 0 COMMENT '1=同步后清理源端已删除的同步记录（仅 external_key 非空）',
  last_sync_at     DATETIME      NULL,
  last_sync_status VARCHAR(16)   NULL COMMENT 'SUCCESS / FAILED',
  last_sync_msg    VARCHAR(512)  NULL,
  created_by       BIGINT        NULL,
  created_at       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ont_map_domain_name (domain_id, name),
  KEY idx_ont_map_domain (domain_id),
  KEY idx_ont_map_ds (datasource_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体映射（外部数据 -> 实例/边）';

CREATE TABLE IF NOT EXISTS ont_sync_log (
  id          BIGINT        NOT NULL AUTO_INCREMENT,
  mapping_id  BIGINT        NOT NULL,
  domain_id   BIGINT        NOT NULL,
  status      VARCHAR(16)   NOT NULL COMMENT 'SUCCESS / FAILED',
  total_rows  INT           NOT NULL DEFAULT 0,
  created_cnt INT           NOT NULL DEFAULT 0,
  updated_cnt INT           NOT NULL DEFAULT 0,
  skipped_cnt INT           NOT NULL DEFAULT 0,
  deleted_cnt INT           NOT NULL DEFAULT 0 COMMENT '清理条数',
  error_msg   VARCHAR(1024) NULL,
  duration_ms BIGINT        NULL,
  created_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_sync_log_mapping (mapping_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体同步日志';

-- 幂等键：外部业务主键 -> 本体实例/边（手工创建的行为 NULL，不受影响）
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_instance' AND COLUMN_NAME = 'external_key');
SET @sql := IF(@exists = 0,
  'ALTER TABLE ont_instance ADD COLUMN external_key VARCHAR(255) NULL COMMENT ''外部业务主键（映射同步用）'', ADD UNIQUE KEY uk_inst_type_ext (object_type_id, external_key)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_edge' AND COLUMN_NAME = 'external_key');
SET @sql := IF(@exists = 0,
  'ALTER TABLE ont_edge ADD COLUMN external_key VARCHAR(255) NULL COMMENT ''外部业务主键（srcKey->dstKey）'', ADD UNIQUE KEY uk_edge_rel_ext (relation_type_id, external_key)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
