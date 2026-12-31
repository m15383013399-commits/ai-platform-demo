-- =====================================================================
-- 合同审查（contract_db）演示业务库：供「本体管理 -> 数据源 / SQL 映射」同步
-- 说明：
--   1. 与业务库 ai_platform 分离，模拟第三方合同管理系统数据库
--   2. 表结构对应合同演示本体域 contract（合同 / 相对方 / 招标项目 / 条款 / 制度）
--   3. 只同步业务数据；异常由本系统「指标规则」按条款结构化数值字段检测生成，不在外部库预置异常表
--   4. 可重复执行：CREATE TABLE IF NOT EXISTS + INSERT IGNORE，不会覆盖已有数据
-- 建议配置（JDBC）：jdbc:mysql://localhost:3306/contract_db
-- =====================================================================
SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS contract_db
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;

USE contract_db;

-- ---------------------------------------------------------------------
-- 1. 合同表：映射对象类型「合同 CONTRACT」
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS contract (
  contract_code VARCHAR(32)  NOT NULL COMMENT '合同编号（业务主键）',
  contract_name VARCHAR(128) NOT NULL COMMENT '合同名称',
  contract_type VARCHAR(32)  NOT NULL COMMENT '合同类型：采购合同/施工合同等',
  amount        VARCHAR(32)  NOT NULL COMMENT '合同金额',
  sign_date     DATE         NOT NULL COMMENT '签订日期',
  PRIMARY KEY (contract_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同表';

INSERT IGNORE INTO contract (contract_code, contract_name, contract_type, amount, sign_date) VALUES
('HT-2026-018', '设备采购合同',     '采购合同', '860万元',  '2026-03-12'),
('HT-2026-021', '厂区改造施工合同', '施工合同', '1250万元', '2026-04-02');

-- ---------------------------------------------------------------------
-- 2. 相对方表：映射对象类型「相对方 PARTY」
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS party (
  party_code    VARCHAR(32)  NOT NULL COMMENT '相对方编码（业务主键）',
  party_name    VARCHAR(128) NOT NULL COMMENT '相对方名称',
  credit_code   VARCHAR(32)  DEFAULT NULL COMMENT '统一社会信用代码',
  capital       VARCHAR(32)  DEFAULT NULL COMMENT '注册资本',
  qualification VARCHAR(128) DEFAULT NULL COMMENT '资质',
  contact       VARCHAR(32)  DEFAULT NULL COMMENT '联系人',
  phone         VARCHAR(32)  DEFAULT NULL COMMENT '联系电话',
  risk_level    VARCHAR(16)  DEFAULT NULL COMMENT '风险等级：高/中/低',
  PRIMARY KEY (party_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同相对方表';

INSERT IGNORE INTO party (party_code, party_name, credit_code, capital, qualification, contact, phone, risk_level) VALUES
('P001', '华信机电有限公司',     '91320000MA1X8K2P7Q', '2000万元', NULL,                 '刘强', '0512-66881234', '中'),
('P002', '恒远建设集团有限公司', '91320000MA1W3T9L5N', '8000万元', '建筑工程施工总承包一级', NULL,   NULL,            '低'),
('P003', '鑫达商贸有限公司',     '91320000MA1Y6R4M2D', '500万元',  NULL,                 '刘强', '0512-66881234', '高');

-- ---------------------------------------------------------------------
-- 3. 招标项目表：映射对象类型「招标项目 PROJECT」；同时提供 BID_FOR / FROM_PROJECT 边
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS bid_project (
  bid_no       VARCHAR(32)  NOT NULL COMMENT '招标编号（业务主键）',
  project_name VARCHAR(128) NOT NULL COMMENT '项目名称',
  budget       VARCHAR(32)  DEFAULT NULL COMMENT '预算金额',
  bid_method   VARCHAR(32)  DEFAULT NULL COMMENT '招标方式',
  winner       VARCHAR(128) DEFAULT NULL COMMENT '中标方',
  PRIMARY KEY (bid_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='招标项目表';

INSERT IGNORE INTO bid_project (bid_no, project_name, budget, bid_method, winner) VALUES
('ZB-2026-007', '2026年设备采购招标项目', '900万元',  '公开招标', '华信机电有限公司'),
('ZB-2026-011', '厂区改造工程招标项目',   '1300万元', '公开招标', '恒远建设集团有限公司');

-- ---------------------------------------------------------------------
-- 4. 条款表：映射对象类型「条款 CLAUSE」；contract_code + clause_code 同时提供 CONTAINS 边
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS contract_clause (
  clause_code        VARCHAR(32)  NOT NULL COMMENT '条款编码（业务主键）',
  clause_name        VARCHAR(128) NOT NULL COMMENT '条款名称',
  contract_code      VARCHAR(32)  NOT NULL COMMENT '所属合同编号（contract.contract_code）',
  content            VARCHAR(500) DEFAULT NULL COMMENT '约定内容',
  prepay_ratio       DECIMAL(6,2) DEFAULT NULL COMMENT '预付款比例（%，结构化字段，供指标规则比较）',
  warranty_months    INT          DEFAULT NULL COMMENT '质保期（月，结构化字段，供指标规则比较）',
  penalty_daily_rate DECIMAL(6,4) DEFAULT NULL COMMENT '逾期违约金日比例（%，结构化字段，供指标规则比较）',
  PRIMARY KEY (clause_code),
  KEY idx_clause_contract (contract_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同条款表';

INSERT IGNORE INTO contract_clause (clause_code, clause_name, contract_code, content, prepay_ratio, warranty_months, penalty_daily_rate) VALUES
('CL-001', '预付款条款（设备采购合同）',     'HT-2026-018', '合同签订后3日内预付合同总额40%', 40.00, NULL, NULL),
('CL-002', '质保条款（设备采购合同）',       'HT-2026-018', '质保期1年，质保金5%',          NULL, 12, NULL),
('CL-003', '违约金条款（厂区改造施工合同）', 'HT-2026-021', '逾期竣工每日按合同总额0.1%支付违约金', NULL, NULL, 0.1000);

-- ---------------------------------------------------------------------
-- 5. 制度表：映射对象类型「制度 POLICY」
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS policy (
  policy_code VARCHAR(32)  NOT NULL COMMENT '制度编码（业务主键）',
  policy_name VARCHAR(128) NOT NULL COMMENT '制度名称',
  doc_no      VARCHAR(64)  DEFAULT NULL COMMENT '文号',
  PRIMARY KEY (policy_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理制度表';

INSERT IGNORE INTO policy (policy_code, policy_name, doc_no) VALUES
('PO-001', '合同管理办法',     'HT-GL-001'),
('PO-002', '招标采购管理办法', 'ZB-GL-002');

-- ---------------------------------------------------------------------
-- 6. 关系表
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS contract_party (
  contract_code VARCHAR(32) NOT NULL COMMENT '合同编号',
  party_code    VARCHAR(32) NOT NULL COMMENT '相对方编码',
  PRIMARY KEY (contract_code, party_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同签约方关系';

INSERT IGNORE INTO contract_party (contract_code, party_code) VALUES
('HT-2026-018', 'P001'),
('HT-2026-021', 'P002');

CREATE TABLE IF NOT EXISTS party_project (
  party_code      VARCHAR(32) NOT NULL COMMENT '相对方编码',
  project_bid_no  VARCHAR(32) NOT NULL COMMENT '招标编号',
  PRIMARY KEY (party_code, project_bid_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='相对方参与投标关系';

INSERT IGNORE INTO party_project (party_code, project_bid_no) VALUES
('P001', 'ZB-2026-007'),
('P003', 'ZB-2026-007'),
('P002', 'ZB-2026-011');

CREATE TABLE IF NOT EXISTS contract_project (
  contract_code  VARCHAR(32) NOT NULL COMMENT '合同编号',
  project_bid_no VARCHAR(32) NOT NULL COMMENT '招标编号',
  PRIMARY KEY (contract_code, project_bid_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同对应招标项目关系';

INSERT IGNORE INTO contract_project (contract_code, project_bid_no) VALUES
('HT-2026-018', 'ZB-2026-007'),
('HT-2026-021', 'ZB-2026-011');
