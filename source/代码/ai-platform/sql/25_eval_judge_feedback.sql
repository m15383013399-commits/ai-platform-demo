-- =====================================================================
-- AI Platform · P2 评测补齐：LLM-as-judge + 人工标注 + 线上反馈
-- 库：ai_platform（MySQL 8）；可重复执行；后端启动 DataInitializer 也会幂等补表 / 补列
-- 执行：docker exec -i mysql-dev mysql -uroot -p123456 ai_platform < sql/25_eval_judge_feedback.sql
-- =====================================================================

USE ai_platform;

-- 评测结果：LLM 评审分 / 理由 / 模型 + 人工标注
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'eval_result' AND COLUMN_NAME = 'judge_score');
SET @sql := IF(@col = 0,
  'ALTER TABLE eval_result ADD COLUMN judge_score DECIMAL(6,4) NULL COMMENT ''LLM-as-judge 评分 0~1'' AFTER completion_tokens',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'eval_result' AND COLUMN_NAME = 'judge_reason');
SET @sql := IF(@col = 0,
  'ALTER TABLE eval_result ADD COLUMN judge_reason VARCHAR(1000) NULL COMMENT ''LLM 评审理由'' AFTER judge_score',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'eval_result' AND COLUMN_NAME = 'judge_model');
SET @sql := IF(@col = 0,
  'ALTER TABLE eval_result ADD COLUMN judge_model VARCHAR(128) NULL COMMENT ''评审所用模型配置名'' AFTER judge_reason',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'eval_result' AND COLUMN_NAME = 'human_score');
SET @sql := IF(@col = 0,
  'ALTER TABLE eval_result ADD COLUMN human_score TINYINT NULL COMMENT ''人工标注：1 赞 / 0 中 / -1 踩'' AFTER judge_model',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'eval_result' AND COLUMN_NAME = 'human_comment');
SET @sql := IF(@col = 0,
  'ALTER TABLE eval_result ADD COLUMN human_comment VARCHAR(500) NULL COMMENT ''人工标注备注'' AFTER human_score',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 评测运行：judge 汇总 + 人工标注覆盖率
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'eval_run' AND COLUMN_NAME = 'avg_judge_score');
SET @sql := IF(@col = 0,
  'ALTER TABLE eval_run ADD COLUMN avg_judge_score DECIMAL(6,4) NULL COMMENT ''LLM 评审分均值 0~1'' AFTER avg_completion_tokens',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'eval_run' AND COLUMN_NAME = 'judge_count');
SET @sql := IF(@col = 0,
  'ALTER TABLE eval_run ADD COLUMN judge_count INT NOT NULL DEFAULT 0 COMMENT ''成功评审的用例数'' AFTER avg_judge_score',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'eval_run' AND COLUMN_NAME = 'human_reviewed');
SET @sql := IF(@col = 0,
  'ALTER TABLE eval_run ADD COLUMN human_reviewed INT NOT NULL DEFAULT 0 COMMENT ''已人工标注的用例数'' AFTER judge_count',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 线上反馈：知识库问答 / 智能体回答的点赞点踩 + 备注；每条回答每人唯一、可改
CREATE TABLE IF NOT EXISTS ai_feedback (
  id           BIGINT        NOT NULL AUTO_INCREMENT,
  biz_type     VARCHAR(16)   NOT NULL COMMENT '业务类型：QA 知识库问答 / AGENT 智能体',
  ref_id       VARCHAR(64)   NOT NULL COMMENT '回答唯一标识（traceId）',
  user_id      BIGINT        NOT NULL,
  username     VARCHAR(64)   NULL,
  score        TINYINT       NOT NULL COMMENT '1 点赞 / -1 点踩 / 0 撤销',
  comment      VARCHAR(500)  NULL COMMENT '可选备注',
  question     VARCHAR(1000) NULL COMMENT '问题快照（便于统计回溯）',
  created_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_feedback_user (biz_type, ref_id, user_id),
  KEY idx_feedback_ref (biz_type, ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='线上回答反馈：点赞点踩 + 备注';
