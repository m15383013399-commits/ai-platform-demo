-- AI Platform · 本体变更与发布工作流（P1-2）
-- 库：ai_platform（MySQL 8）；可重复执行（CREATE TABLE IF NOT EXISTS）
-- 后端启动时 DataInitializer.ensureOntologyChangeTable / ensureOntologyChangePerm 也会幂等建表并授权。

USE ai_platform;

-- 变更申请单：提交时冻结草稿快照（after_json）与基线（before_json），算 diff；
-- 审批通过后按 after_json 发布版本（ont_version），驳回/撤回不影响草稿。
CREATE TABLE IF NOT EXISTS ont_change (
  id                BIGINT       NOT NULL AUTO_INCREMENT,
  domain_id         BIGINT       NOT NULL COMMENT '所属本体域',
  version_label     VARCHAR(64)  NULL COMMENT '申请发布的版本标签，如 V1',
  change_note       VARCHAR(512) NULL COMMENT '变更说明',
  role_code         VARCHAR(40)  NOT NULL COMMENT '审批角色编码（ADMIN / ORG_ADMIN / MODELER 等）',
  status            VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING 待审批 / APPROVED 已通过 / REJECTED 已驳回 / CANCELED 已撤回',
  before_json       MEDIUMTEXT   NULL COMMENT '基线快照（上次已发布版本 schema）',
  after_json        MEDIUMTEXT   NOT NULL COMMENT '提交时冻结的草稿快照（审批通过时按此发布）',
  diff_json         MEDIUMTEXT   NULL COMMENT '前后快照差异（JSON）',
  snapshot_sha256   VARCHAR(64)  NULL COMMENT 'after_json 的 sha256（判断提交后草稿是否又改动）',
  summary           VARCHAR(512) NULL COMMENT '变更摘要',
  type_added        INT          NOT NULL DEFAULT 0,
  type_updated      INT          NOT NULL DEFAULT 0,
  type_removed      INT          NOT NULL DEFAULT 0,
  rel_added         INT          NOT NULL DEFAULT 0,
  rel_updated       INT          NOT NULL DEFAULT 0,
  rel_removed       INT          NOT NULL DEFAULT 0,
  submitter_id      BIGINT       NULL COMMENT '提交人 user_id',
  submitter_name    VARCHAR(64)  NULL,
  approver_id       BIGINT       NULL COMMENT '审批人 user_id',
  approver_name     VARCHAR(64)  NULL,
  decision_comment  VARCHAR(512) NULL COMMENT '审批意见',
  decided_at        DATETIME     NULL,
  version_id        BIGINT       NULL COMMENT '通过后生成的 ont_version.id',
  version_tag       VARCHAR(32)  NULL COMMENT '通过后生成的版本标签',
  created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_ont_change_domain (domain_id, status),
  KEY idx_ont_change_status (status, role_code),
  KEY idx_ont_change_submitter (submitter_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体变更申请单';

-- 权限点：本体变更审批（授 ADMIN / MODELER / ORG_ADMIN；DataInitializer 启动时也会补）
INSERT INTO sys_permission(code, name, module, type, sort)
SELECT 'ontology:approve', '本体变更审批', '本体', 'BUTTON', 12
WHERE NOT EXISTS (SELECT 1 FROM sys_permission WHERE code = 'ontology:approve');

INSERT INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'ontology:approve'
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN')
  AND NOT EXISTS (SELECT 1 FROM sys_role_permission rp WHERE rp.role_id = r.id AND rp.permission_id = p.id);
