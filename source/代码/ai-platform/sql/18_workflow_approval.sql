-- AI Platform · 工作流人工审批（HITL）：审批任务表 + workflow_run 断点续跑字段 + 权限点
-- 库：ai_platform（MySQL 8）；可重复执行

USE ai_platform;

-- 审批任务：一次运行可有多个审批节点，逐个生成任务（遇第一个 PENDING 即暂停）
CREATE TABLE IF NOT EXISTS workflow_approval (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  run_id          BIGINT       NOT NULL COMMENT 'workflow_run.id',
  workflow_id     BIGINT       NOT NULL COMMENT '工作流 id',
  node_id         VARCHAR(40)  NOT NULL COMMENT '审批节点 id',
  node_label      VARCHAR(64)  NULL COMMENT '审批节点名称快照',
  role_code       VARCHAR(40)  NOT NULL COMMENT '审批角色 code（ADMIN / ORG_ADMIN / MODELER）',
  status          VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING 待审批 / APPROVED 已通过 / REJECTED 已驳回 / CANCELED 已取消',
  comment         VARCHAR(500) NULL COMMENT '审批意见',
  approver_id     BIGINT       NULL COMMENT '审批人 user_id',
  approver_name   VARCHAR(64)  NULL COMMENT '审批人姓名快照',
  decided_at      DATETIME     NULL COMMENT '审批时间',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_wf_approval_run (run_id),
  KEY idx_wf_approval_status (status, role_code),
  KEY idx_wf_approval_workflow (workflow_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工作流人工审批任务';

-- workflow_run 断点续跑字段（幂等补列）
ALTER TABLE workflow_run
  ADD COLUMN resume_json MEDIUMTEXT NULL COMMENT '审批暂停时的执行上下文快照（ExecState + 进度）' AFTER node_runs_json,
  ADD COLUMN current_node VARCHAR(40) NULL COMMENT '暂停所在的审批节点 id' AFTER resume_json,
  ADD COLUMN submitter_id BIGINT NULL COMMENT '运行发起人 user_id（审批待办展示用）' AFTER user_id;

-- run 状态扩展注释：SUCCESS / ERROR / WAITING（等待审批）/ REJECTED（审批驳回）
ALTER TABLE workflow_run MODIFY COLUMN status VARCHAR(16) NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS / ERROR / WAITING / REJECTED';

-- 权限点：审批待办查看 / 审批操作
INSERT IGNORE INTO sys_permission(code, name, module, type, sort)
VALUES ('workflow:approve', '工作流审批', '工作流', 'BUTTON', 47);

INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'workflow:approve'
WHERE r.code IN ('ADMIN', 'MODELER', 'ORG_ADMIN');
