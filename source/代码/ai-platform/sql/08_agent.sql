-- AI Platform · M2 智能体（agent / agent_conversation / agent_message）
-- 库：ai_platform（MySQL 8）；可重复执行

USE ai_platform;

-- 智能体配置：系统提示词 + 绑定知识库 + 绑定本体域 + 模型 + 召回参数
CREATE TABLE IF NOT EXISTS agent (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  org_id        BIGINT       NOT NULL DEFAULT 0 COMMENT '所属组织（数据范围过滤用）',
  name          VARCHAR(64)  NOT NULL COMMENT '智能体名称',
  description   VARCHAR(255) NULL COMMENT '简介',
  system_prompt TEXT         NOT NULL COMMENT '系统提示词（角色/职责/回答风格）',
  model_id      BIGINT       NULL COMMENT '指定对话模型 id；NULL 使用默认模型',
  kb_ids        JSON         NULL COMMENT '绑定的知识库 id 数组，如 [5]',
  domain_id     BIGINT       NULL COMMENT '绑定的本体域 id；NULL 不绑定本体',
  top_k         INT          NOT NULL DEFAULT 4 COMMENT '知识库召回切片数（1~8）',
  ont_top_k     INT          NOT NULL DEFAULT 8 COMMENT '本体召回实例数（1~20）',
  status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  created_by    BIGINT       NULL COMMENT '创建人 user_id',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_agent_org (org_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体配置';

-- 会话（每个用户对每个智能体各自独立）
CREATE TABLE IF NOT EXISTS agent_conversation (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  agent_id   BIGINT       NOT NULL COMMENT '智能体 id',
  org_id     BIGINT       NOT NULL DEFAULT 0 COMMENT '所属组织（同智能体）',
  user_id    BIGINT       NOT NULL COMMENT '所属用户',
  title      VARCHAR(128) NOT NULL COMMENT '会话标题（首问截断）',
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_conv_agent_user (agent_id, user_id),
  KEY idx_conv_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体会话';

-- 会话消息（user / assistant），assistant 消息落引用与本体依据快照
CREATE TABLE IF NOT EXISTS agent_message (
  id                BIGINT    NOT NULL AUTO_INCREMENT,
  conversation_id   BIGINT    NOT NULL COMMENT '所属会话',
  role              VARCHAR(16) NOT NULL COMMENT 'user / assistant',
  content           MEDIUMTEXT NOT NULL COMMENT '消息正文',
  refs_json         TEXT      NULL COMMENT '知识库引用片段 JSON（List<SearchHitVO>）',
  facts_json        TEXT      NULL COMMENT '本体依据 JSON（domainName / instances / edges）',
  model             VARCHAR(64) NULL COMMENT '实际调用模型名',
  model_name        VARCHAR(64) NULL COMMENT '模型配置名称',
  prompt_tokens     INT       NULL,
  completion_tokens INT       NULL,
  created_at        DATETIME  NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_msg_conv (conversation_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体会话消息';

-- 权限点：智能体编辑（写接口 / 新建 / 编辑 / 删除）
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('agent:edit', '智能体编辑', '智能体', 'BUTTON', 31);

-- 授予超级管理员 / 本体建模师 / 组织管理员（与知识库编辑一致）
INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'agent:edit'
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');
