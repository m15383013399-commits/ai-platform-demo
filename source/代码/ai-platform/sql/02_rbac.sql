-- AI Platform · 人员组织权限（RBAC）建表脚本
-- 库：ai_platform（MySQL 8）；可重复执行

USE ai_platform;

-- 组织（部门树）
CREATE TABLE IF NOT EXISTS sys_org (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  parent_id  BIGINT       NOT NULL DEFAULT 0 COMMENT '父组织ID，0=根',
  code       VARCHAR(64)  NOT NULL COMMENT '组织编码',
  name       VARCHAR(128) NOT NULL COMMENT '组织名称',
  sort       INT          NOT NULL DEFAULT 0 COMMENT '同级排序',
  status     TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_org_code (code),
  KEY idx_org_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='组织/部门';

-- 用户
CREATE TABLE IF NOT EXISTS sys_user (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  username      VARCHAR(64)  NOT NULL COMMENT '登录名',
  password      VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
  real_name     VARCHAR(64)  NOT NULL COMMENT '姓名',
  org_id        BIGINT       NULL COMMENT '所属组织',
  phone         VARCHAR(32)  NULL,
  email         VARCHAR(128) NULL,
  status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  remark        VARCHAR(255) NULL,
  last_login_at DATETIME     NULL,
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_username (username),
  KEY idx_user_org (org_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户';

-- 角色（data_scope 为数据权限：ALL / ORG_AND_CHILD / ORG / SELF）
CREATE TABLE IF NOT EXISTS sys_role (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  code        VARCHAR(64)  NOT NULL COMMENT '角色编码',
  name        VARCHAR(128) NOT NULL COMMENT '角色名称',
  description VARCHAR(512) NULL,
  data_scope  VARCHAR(20)  NOT NULL DEFAULT 'ORG_AND_CHILD' COMMENT '数据范围',
  status      TINYINT      NOT NULL DEFAULT 1,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_role_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色';

-- 用户-角色
CREATE TABLE IF NOT EXISTS sys_user_role (
  user_id BIGINT NOT NULL,
  role_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, role_id),
  KEY idx_ur_role (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户角色关联';

-- 权限点（菜单 / 按钮）
CREATE TABLE IF NOT EXISTS sys_permission (
  id     BIGINT      NOT NULL AUTO_INCREMENT,
  code   VARCHAR(64) NOT NULL COMMENT '权限编码，如 ontology:edit',
  name   VARCHAR(128) NOT NULL,
  module VARCHAR(32) NOT NULL COMMENT '所属模块：概览/本体/知识库/智能体/工具/系统',
  type   VARCHAR(16) NOT NULL DEFAULT 'MENU' COMMENT 'MENU 菜单 / BUTTON 按钮',
  sort   INT         NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_perm_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='权限点';

-- 角色-权限
CREATE TABLE IF NOT EXISTS sys_role_permission (
  role_id       BIGINT NOT NULL,
  permission_id BIGINT NOT NULL,
  PRIMARY KEY (role_id, permission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色权限关联';
