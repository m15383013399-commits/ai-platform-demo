-- =====================================================================
-- AI Platform · P0 MCP 客户端：mcp_server 表 + tool_def 增量列 + tool:mcp 权限点
-- 库：ai_platform（MySQL 8）；可重复执行；后端启动 DataInitializer 也会幂等补表 / 补列
-- 执行：docker exec -i mysql-dev mysql -uroot -p123456 ai_platform < sql/24_mcp.sql
-- =====================================================================

USE ai_platform;

-- MCP 服务：外部 Model Context Protocol 服务端（Streamable HTTP）
-- 认证信息以 enc:v1: 前缀密文存 auth_enc：BEARER 存令牌密文；HEADER 存请求头 JSON 数组密文
CREATE TABLE IF NOT EXISTS mcp_server (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  org_id       BIGINT       NOT NULL DEFAULT 0 COMMENT '所属组织（数据范围过滤用）',
  name         VARCHAR(64)  NOT NULL COMMENT 'MCP 服务名称',
  transport    VARCHAR(16)  NOT NULL DEFAULT 'HTTP' COMMENT '传输方式：HTTP = Streamable HTTP（MCP 2025+）',
  endpoint     VARCHAR(500) NOT NULL COMMENT 'MCP 端点（Streamable HTTP，如 https://host/mcp）',
  auth_type    VARCHAR(10)  NOT NULL DEFAULT 'NONE' COMMENT '认证方式：NONE / BEARER / HEADER',
  auth_enc     TEXT         NULL COMMENT '认证密文（enc:v1:）：BEARER 令牌密文 / HEADER 请求头 JSON 密文',
  status       TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  last_sync_at DATETIME     NULL COMMENT '最近一次成功同步时间',
  last_error   VARCHAR(500) NULL COMMENT '最近一次同步 / 连接失败原因',
  created_by   BIGINT       NULL COMMENT '创建人 user_id',
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_mcp_name (name),
  KEY idx_mcp_org (org_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='MCP 服务';

-- tool_def 增量列：MCP 工具所属服务与远程工具原名
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tool_def' AND COLUMN_NAME = 'server_id');
SET @sql := IF(@col = 0,
  'ALTER TABLE tool_def ADD COLUMN server_id BIGINT NULL COMMENT ''MCP 工具所属 MCP 服务 id'' AFTER params_json',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tool_def' AND COLUMN_NAME = 'remote_name');
SET @sql := IF(@col = 0,
  'ALTER TABLE tool_def ADD COLUMN remote_name VARCHAR(128) NULL COMMENT ''MCP 服务端工具原始名称'' AFTER server_id',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 权限点：MCP 服务管理（新建 / 编辑 / 删除 / 测试连接 / 同步工具）
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('tool:mcp', 'MCP 服务管理', '工具', 'BUTTON', 33);

INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'tool:mcp'
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');

-- 已有工具查看权限的角色也补上工具查看（保证能看到 MCP 服务页签）
INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'tool:view'
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');
