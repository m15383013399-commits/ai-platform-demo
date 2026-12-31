-- AI Platform · M1 知识库（kb_）建表脚本
-- 库：ai_platform（MySQL 8）；可重复执行

USE ai_platform;

-- 知识库
CREATE TABLE IF NOT EXISTS kb_base (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  org_id      BIGINT       NOT NULL DEFAULT 0 COMMENT '所属组织（数据范围过滤用）',
  code        VARCHAR(64)  NOT NULL COMMENT '知识库编码',
  name        VARCHAR(128) NOT NULL COMMENT '知识库名称',
  description VARCHAR(512) NULL,
  status      TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  created_by  BIGINT       NULL COMMENT '创建人 user_id',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_kb_code (code),
  KEY idx_kb_org (org_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识库';

-- 文档（解析后的原文也落一份，便于查切片来源）
CREATE TABLE IF NOT EXISTS kb_document (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  kb_id       BIGINT       NOT NULL COMMENT '所属知识库',
  org_id      BIGINT       NOT NULL DEFAULT 0 COMMENT '所属组织',
  name        VARCHAR(255) NOT NULL COMMENT '文件名',
  file_type   VARCHAR(16)  NOT NULL COMMENT 'docx / pdf / txt / md',
  file_size   BIGINT       NOT NULL DEFAULT 0 COMMENT '字节数',
  char_count  INT          NOT NULL DEFAULT 0 COMMENT '解析后字符数',
  chunk_count INT          NOT NULL DEFAULT 0 COMMENT '切片数',
  raw_text    LONGTEXT     NULL COMMENT '解析出的纯文本（表格为 markdown）',
  status      TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 0异常',
  created_by  BIGINT       NULL,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_kbdoc_kb (kb_id),
  KEY idx_kbdoc_org (org_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识库文档';

-- 切片（结构感知切出来的块，TEXT / TABLE）
CREATE TABLE IF NOT EXISTS kb_chunk (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  doc_id     BIGINT       NOT NULL COMMENT '所属文档',
  kb_id      BIGINT       NOT NULL COMMENT '所属知识库',
  org_id     BIGINT       NOT NULL DEFAULT 0 COMMENT '所属组织',
  seq        INT          NOT NULL DEFAULT 0 COMMENT '文档内切片序号，从 1 开始',
  section    VARCHAR(512) NULL COMMENT '章节路径，如 第一章 总则 > 1.2 适用范围',
  chunk_type VARCHAR(16)  NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT / TABLE',
  content    TEXT         NOT NULL COMMENT '切片内容（表格为 markdown）',
  char_count INT          NOT NULL DEFAULT 0 COMMENT '字符数',
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_kbchunk_doc (doc_id, seq),
  KEY idx_kbchunk_kb (kb_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识库切片';

-- 权限点：知识库编辑（knowledge:view 已有）
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('knowledge:edit', '知识库编辑', '知识库', 'BUTTON', 21);

-- 默认授权：超级管理员、本体建模师、组织管理员可编辑知识库；只读访客不给
INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'knowledge:edit'
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');
