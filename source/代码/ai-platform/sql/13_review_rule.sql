-- AI Platform · 本体审查指标规则（review_rule）
-- 库：ai_platform（MySQL 8）；可重复执行
-- 说明：按对象属性阈值自动判定异常（如 预付款比例 > 30 判为异常），命中时自动生成异常实例及
--       「检测对象 --命中异常--> 异常」「异常 --违反制度--> 制度」关系。
--       后端启动时 DataInitializer 也会自动建表（ensureReviewRuleTable），本脚本用于手工/初始化环境。

USE ai_platform;

CREATE TABLE IF NOT EXISTS review_rule (
  id            BIGINT        NOT NULL AUTO_INCREMENT,
  domain_id     BIGINT        NOT NULL COMMENT '所属本体域',
  code          VARCHAR(64)   NOT NULL COMMENT '规则编码（域内唯一；生成异常/边的 external_key 前缀 RULE:{code}:）',
  name          VARCHAR(128)  NOT NULL COMMENT '规则名称',
  object_type_id BIGINT       NOT NULL COMMENT '检测对象类型 id（如条款 CLAUSE）',
  field_key     VARCHAR(128)  NOT NULL COMMENT '参与比较的属性名（实例 props_json 的 key，如 预付款比例(%)）',
  operator      VARCHAR(16)   NOT NULL COMMENT '比较符：GT / GTE / LT / LTE / EQ / BETWEEN',
  threshold     DECIMAL(18,4) NOT NULL COMMENT '阈值',
  threshold2    DECIMAL(18,4) NULL COMMENT 'BETWEEN 上限',
  severity      VARCHAR(16)   NOT NULL DEFAULT '中' COMMENT '严重程度：高/中/低',
  anomaly_name  VARCHAR(128)  NULL COMMENT '异常实例名称模板（留空用规则名称；支持 {name} {field} {value} {threshold} {threshold2}）',
  anomaly_desc  VARCHAR(512)  NULL COMMENT '异常描述模板（同上占位符）',
  policy_code   VARCHAR(64)   NULL COMMENT '依据制度（POLICY 实例 external_key），可空',
  status        TINYINT       NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  last_run_at   DATETIME      NULL COMMENT '最近一次检测时间',
  last_hit_count INT          NULL COMMENT '最近一次命中数',
  created_by    BIGINT        NULL,
  created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_review_rule_domain_code (domain_id, code),
  KEY idx_review_rule_domain (domain_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本体审查指标规则（阈值 -> 自动生成异常实例）';
