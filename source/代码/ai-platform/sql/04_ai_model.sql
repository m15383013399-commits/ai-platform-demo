-- AI Platform · 对话模型配置表（页面配置，OpenAI 兼容接口）
-- 库：ai_platform（MySQL 8）；可重复执行

USE ai_platform;

CREATE TABLE IF NOT EXISTS ai_model (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  name        VARCHAR(64)  NOT NULL COMMENT '配置名称（页面展示）',
  provider    VARCHAR(32)  NOT NULL DEFAULT 'custom' COMMENT '供应商：deepseek / custom',
  base_url    VARCHAR(255) NOT NULL COMMENT 'OpenAI 兼容接口地址，如 https://api.deepseek.com',
  model       VARCHAR(128) NOT NULL COMMENT '模型名，如 deepseek-chat',
  api_key     VARCHAR(255) NOT NULL COMMENT 'API Key（页面接口只返回脱敏值）',
  temperature DECIMAL(3,2) NOT NULL DEFAULT 0.30 COMMENT '采样温度 0~2',
  max_tokens  INT          NOT NULL DEFAULT 1024 COMMENT '最大输出 token',
  is_default  TINYINT      NOT NULL DEFAULT 0 COMMENT '1 默认（RAG 问答使用）',
  status      TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  created_by  BIGINT       NULL,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ai_model_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对话模型配置';

-- 权限点：模型配置（系统管理菜单）
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('system:ai', '模型配置', '系统', 'MENU', 53);

-- 默认只授给超级管理员
INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'system:ai'
WHERE r.code = 'ADMIN';
