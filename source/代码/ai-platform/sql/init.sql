-- AI Platform · M0 本体管理 建表脚本
-- 库：ai_platform（MySQL 8）

CREATE DATABASE IF NOT EXISTS ai_platform DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE ai_platform;

-- 域：一个域 = 一套独立的本体（例如：企业风险管理）
CREATE TABLE IF NOT EXISTS ont_domain (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  code        VARCHAR(64)  NOT NULL COMMENT '域编码',
  name        VARCHAR(128) NOT NULL COMMENT '域名称',
  description VARCHAR(512) NULL,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_domain_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体域';

-- 对象类型：类（如：组织、风险点、控制措施、制度）
CREATE TABLE IF NOT EXISTS ont_object_type (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  domain_id   BIGINT       NOT NULL,
  code        VARCHAR(64)  NOT NULL COMMENT '类型编码',
  name        VARCHAR(128) NOT NULL COMMENT '类型名称',
  color       VARCHAR(32)  NOT NULL DEFAULT '#4E7FFF' COMMENT '图节点颜色',
  description VARCHAR(512) NULL,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ot_domain_code (domain_id, code),
  KEY idx_ot_domain (domain_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体对象类型';

-- 关系类型：有向边约束（源类型 -> 目标类型）
CREATE TABLE IF NOT EXISTS ont_relation_type (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  domain_id   BIGINT       NOT NULL,
  code        VARCHAR(64)  NOT NULL COMMENT '关系编码',
  name        VARCHAR(128) NOT NULL COMMENT '关系名称',
  src_type_id BIGINT       NOT NULL COMMENT '源对象类型',
  dst_type_id BIGINT       NOT NULL COMMENT '目标对象类型',
  description VARCHAR(512) NULL,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_rt_domain_code (domain_id, code),
  KEY idx_rt_domain (domain_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体关系类型';

-- 实例：对象类型的实体（图节点），props_json 存任意属性
CREATE TABLE IF NOT EXISTS ont_instance (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  domain_id      BIGINT       NOT NULL,
  object_type_id BIGINT       NOT NULL,
  name           VARCHAR(255) NOT NULL,
  props_json     JSON         NULL,
  created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_inst_domain_type (domain_id, object_type_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体实例';

-- 边：实例之间的关系（图关系），relation_type_id 约束语义
CREATE TABLE IF NOT EXISTS ont_edge (
  id               BIGINT   NOT NULL AUTO_INCREMENT,
  domain_id        BIGINT   NOT NULL,
  relation_type_id BIGINT   NOT NULL,
  src_instance_id  BIGINT   NOT NULL,
  dst_instance_id  BIGINT   NOT NULL,
  props_json       JSON     NULL,
  created_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_edge_domain (domain_id),
  KEY idx_edge_rel (relation_type_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体边';
