-- =====================================================================
-- AI Platform · P4 提示词管理 + Skill 打包
-- 库：ai_platform（MySQL 8）；可重复执行；后端启动 DataInitializer 也会幂等建表 / 补权限 / 写入演示模板
--   - ai_prompt：提示词模板（{{变量}}、当前版本号、状态）
--   - ai_prompt_version：版本快照（内容变更 / 回滚新增一条，不覆盖历史）
-- 执行：docker exec -i mysql-dev mysql -uroot -p123456 ai_platform < sql/27_p4_prompt_skill.sql
-- =====================================================================

USE ai_platform;

CREATE TABLE IF NOT EXISTS ai_prompt (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  org_id      BIGINT       NOT NULL DEFAULT 0 COMMENT '所属组织（0 表示全局）',
  code        VARCHAR(64)  NOT NULL COMMENT '提示词编码（唯一）',
  name        VARCHAR(64)  NOT NULL COMMENT '提示词名称',
  scene       VARCHAR(16)  NOT NULL DEFAULT 'AGENT' COMMENT '场景：AGENT / QA / WORKFLOW / JUDGE / OTHER',
  description VARCHAR(255) NULL COMMENT '说明',
  content     TEXT         NOT NULL COMMENT '提示词内容，支持 {{变量}}',
  version     INT          NOT NULL DEFAULT 1 COMMENT '当前版本号',
  status      TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  created_by  BIGINT       NULL,
  updated_by  BIGINT       NULL,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ai_prompt_code (code),
  KEY idx_ai_prompt_scene (scene)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='提示词模板';

CREATE TABLE IF NOT EXISTS ai_prompt_version (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  prompt_id       BIGINT       NOT NULL COMMENT '提示词模板 id',
  version         INT          NOT NULL COMMENT '版本号（从 1 开始）',
  content         TEXT         NOT NULL COMMENT '该版本内容快照',
  change_note     VARCHAR(255) NULL COMMENT '变更说明',
  created_by      BIGINT       NULL,
  created_by_name VARCHAR(64)  NULL COMMENT '操作人姓名',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ai_prompt_version (prompt_id, version),
  KEY idx_ai_prompt_version_prompt (prompt_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='提示词版本快照';

-- 权限点：提示词查看（菜单）/ 提示词编辑（新建、编辑、删除、回滚、导入 Skill）
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('prompt:view', '提示词', '提示词', 'MENU', 60);

INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('prompt:edit', '提示词编辑', '提示词', 'BUTTON', 61);

INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code IN ('prompt:view', 'prompt:edit')
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');
