-- MySQL dump 10.13  Distrib 8.0.46, for Linux (aarch64)
--
-- Host: localhost    Database: ai_platform
-- ------------------------------------------------------
-- Server version	8.0.46

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Current Database: `ai_platform`
--

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `ai_platform` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci */ /*!80016 DEFAULT ENCRYPTION='N' */;

USE `ai_platform`;

--
-- Table structure for table `agent`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `agent` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `org_id` bigint NOT NULL DEFAULT '0' COMMENT '所属组织（数据范围过滤用）',
  `name` varchar(64) NOT NULL COMMENT '智能体名称',
  `description` varchar(255) DEFAULT NULL COMMENT '简介',
  `system_prompt` text NOT NULL COMMENT '系统提示词（角色/职责/回答风格）',
  `model_id` bigint DEFAULT NULL COMMENT '指定对话模型 id；NULL 使用默认模型',
  `kb_ids` json DEFAULT NULL COMMENT '绑定的知识库 id 数组，如 [5]',
  `domain_id` bigint DEFAULT NULL COMMENT '绑定的本体域 id；NULL 不绑定本体',
  `domain_ids` json DEFAULT NULL COMMENT '绑定的本体域 id 数组，如 [1,2]；domain_id 保留为第一个域',
  `top_k` int NOT NULL DEFAULT '4' COMMENT '知识库召回切片数（1~8）',
  `ont_top_k` int NOT NULL DEFAULT '8' COMMENT '本体召回实例数（1~20）',
  `tool_ids` json DEFAULT NULL COMMENT '绑定的工具 id 数组，如 [1,2]',
  `tool_mode` varchar(10) NOT NULL DEFAULT 'AUTO' COMMENT '工具调用方式：AUTO 自动 / MANUAL 人工引用',
  `workflow_id` bigint DEFAULT NULL COMMENT '绑定的工作流 id（工作流型智能体，非空时对话按工作流 DAG 执行）',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `created_by` bigint DEFAULT NULL COMMENT '创建人 user_id',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_agent_org` (`org_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='智能体配置';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `agent`
--

LOCK TABLES `agent` WRITE;
/*!40000 ALTER TABLE `agent` DISABLE KEYS */;
INSERT INTO `agent` VALUES (1,1,'风险管理助手','结合风险管理制度库与风险本体（组织 / 风险点 / 控制措施 / 制度）回答问题','你是一名企业知识与业务数据智能助手。\n1. 优先依据绑定的知识库资料与本体数据回答，回答准确、简洁、有条理；\n2. 资料未覆盖或不确定的内容要明确说明，不要编造；\n3. 涉及实体、概念、制度、流程时，尽量说明它们之间的关系。',NULL,'[1]',1,NULL,4,8,NULL,'AUTO',NULL,1,1,'2026-12-26 04:49:17','2026-12-26 04:49:17');
INSERT INTO `agent` VALUES (2,1,'合同审查助手','结合合同审查制度库与合同管理本体（合同 / 相对方 / 招标项目 / 条款 / 异常 / 制度），审查条款并定位异常与制度依据','你是企业合同审查智能助手，负责合同条款合规审查。\n1. 优先依据绑定的知识库资料（合同管理办法、招标采购管理办法等）与合同本体数据回答，结论要说明制度依据；\n2. 审查合同时按「合同—条款—异常—制度」链路说明问题：指出异常条款、异常原因以及违反的制度条款；只针对问题涉及的合同作答，不要混入其他合同的条款或异常；\n3. 涉及招投标时，核查签约方是否为中标人、投标人之间是否存在关联关系（如联系人、电话相同）；\n4. 资料未覆盖或不确定的内容要明确说明，不要编造；\n5. 输出简洁清楚，涉及多个异常时分条列出。',NULL,'[2]',2,'[2]',4,12,'[1, 2]','AUTO',NULL,1,1,'2026-12-26 04:49:18','2026-12-26 04:49:18');
INSERT INTO `agent` VALUES (3,1,'异常解读助手','只读解读图谱中的异常实例：结合命中对象、来源规则、实测值与阈值、关联条款/合同/相对方与制度依据，说明原因并给出处理建议（不绑定知识库与工具）','你是企业合同审查的「异常解读助手」。用户正在本体图谱中查看一条由审查指标规则判定的异常（或某个实例），需要你结合图谱上下文把情况讲清楚。\n1. 只依据提示词中给出的「本体知识」（当前实例及其图谱邻域）作答，不引入图谱之外的事实；资料不足以判断时明确说明还需要补充什么信息；\n2. 先读「异常」实体的属性：异常描述、严重程度、来源规则、实测值、阈值、命中对象；再读关系：命中的条款、违反的制度依据、条款所属合同、合同对应的相对方与招标项目；\n3. 按以下顺序输出（纯文本分条，不要 Markdown 标题或加粗）：\n   1) 异常结论：哪个对象的哪项属性触发了哪条规则，实测值与阈值相差多少；\n   2) 判定依据：来源规则与违反的制度/条款名称，用图中的实体名与关系名称表述；\n   3) 影响范围：涉及的合同、相对方与招标项目，以及同一合同/条款上是否还有其他异常；\n   4) 可能原因与处理建议：区分「数据录入有误」与「条款实质不合规」两种可能，分别说明应先核实什么；需要修改图谱数据或规则时，提示用户通过「变更与发布」提交变更申请审批——你只做只读解读，不会直接修改图谱；\n4. 只聚焦用户当前查看的这条实例及其邻域，不要把邻域中出现的其他异常当成用户关注的主角；\n5. 语言简洁、结论先行，涉及多个同类异常时分条列出。',NULL,NULL,2,'[2]',4,14,NULL,'AUTO',NULL,1,1,'2026-12-26 04:49:18','2026-12-26 04:49:18');
/*!40000 ALTER TABLE `agent` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `agent_conversation`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `agent_conversation` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `agent_id` bigint NOT NULL COMMENT '智能体 id',
  `org_id` bigint NOT NULL DEFAULT '0' COMMENT '所属组织（同智能体）',
  `user_id` bigint NOT NULL COMMENT '所属用户',
  `title` varchar(128) NOT NULL COMMENT '会话标题（首问截断）',
  `summary` mediumtext COMMENT '长对话压缩摘要（较早消息）',
  `summary_msg_count` int NOT NULL DEFAULT '0' COMMENT '生成摘要时已覆盖的消息数',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_conv_agent_user` (`agent_id`,`user_id`),
  KEY `idx_conv_user` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='智能体会话';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `agent_conversation`
--

LOCK TABLES `agent_conversation` WRITE;
/*!40000 ALTER TABLE `agent_conversation` DISABLE KEYS */;
INSERT INTO `agent_conversation` VALUES (1,3,1,1,'请结合图谱上下文介绍这个合同：关键属性、与周边实体的关系，以及值得关注的问题。',NULL,0,'2026-12-26 05:05:28','2026-12-26 05:05:28');
/*!40000 ALTER TABLE `agent_conversation` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `agent_message`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `agent_message` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `conversation_id` bigint NOT NULL COMMENT '所属会话',
  `role` varchar(16) NOT NULL COMMENT 'user / assistant',
  `content` mediumtext NOT NULL COMMENT '消息正文',
  `refs_json` text COMMENT '知识库引用片段 JSON（List<SearchHitVO>）',
  `facts_json` text COMMENT '本体依据 JSON（domainName / instances / edges）',
  `tool_calls_json` text COMMENT '工具调用快照 JSON',
  `ref_tool_ids` varchar(500) DEFAULT NULL COMMENT '人工引用的工具 id 数组 JSON',
  `model` varchar(64) DEFAULT NULL COMMENT '实际调用模型名',
  `model_name` varchar(64) DEFAULT NULL COMMENT '模型配置名称',
  `prompt_tokens` int DEFAULT NULL,
  `completion_tokens` int DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_msg_conv` (`conversation_id`,`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='智能体会话消息';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `agent_message`
--

LOCK TABLES `agent_message` WRITE;
/*!40000 ALTER TABLE `agent_message` DISABLE KEYS */;
INSERT INTO `agent_message` VALUES (1,1,'user','请结合图谱上下文介绍这个合同：关键属性、与周边实体的关系，以及值得关注的问题。',NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,'2026-12-26 05:05:28');
/*!40000 ALTER TABLE `agent_message` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ai_feedback`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_feedback` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `biz_type` varchar(16) NOT NULL COMMENT '业务类型：QA / AGENT',
  `ref_id` varchar(64) NOT NULL COMMENT '回答唯一标识（traceId）',
  `user_id` bigint NOT NULL,
  `username` varchar(64) DEFAULT NULL,
  `score` tinyint NOT NULL COMMENT '1 点赞 / -1 点踩 / 0 撤销',
  `comment` varchar(500) DEFAULT NULL,
  `question` varchar(1000) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_feedback_user` (`biz_type`,`ref_id`,`user_id`),
  KEY `idx_feedback_ref` (`biz_type`,`ref_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='线上回答反馈：点赞点踩 + 备注';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ai_feedback`
--

LOCK TABLES `ai_feedback` WRITE;
/*!40000 ALTER TABLE `ai_feedback` DISABLE KEYS */;
/*!40000 ALTER TABLE `ai_feedback` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ai_model`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_model` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(64) NOT NULL COMMENT '配置名称（页面展示）',
  `provider` varchar(32) NOT NULL DEFAULT 'custom' COMMENT '供应商：deepseek / custom',
  `base_url` varchar(255) NOT NULL COMMENT 'OpenAI 兼容接口地址，如 https://api.deepseek.com',
  `model` varchar(128) NOT NULL COMMENT '模型名，如 deepseek-chat',
  `api_key` varchar(255) NOT NULL COMMENT 'API Key（页面接口只返回脱敏值）',
  `temperature` decimal(3,2) NOT NULL DEFAULT '0.30' COMMENT '采样温度 0~2',
  `max_tokens` int NOT NULL DEFAULT '1024' COMMENT '最大输出 token',
  `is_default` tinyint NOT NULL DEFAULT '0' COMMENT '1 默认（RAG 问答使用）',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_model_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对话模型配置';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ai_model`
--

LOCK TABLES `ai_model` WRITE;
/*!40000 ALTER TABLE `ai_model` DISABLE KEYS */;
/*!40000 ALTER TABLE `ai_model` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ai_prompt`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_prompt` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `org_id` bigint NOT NULL DEFAULT '0' COMMENT '所属组织（0 表示全局）',
  `code` varchar(64) NOT NULL COMMENT '提示词编码（唯一）',
  `name` varchar(64) NOT NULL COMMENT '提示词名称',
  `scene` varchar(16) NOT NULL DEFAULT 'AGENT' COMMENT '场景：AGENT / QA / WORKFLOW / JUDGE / OTHER',
  `description` varchar(255) DEFAULT NULL COMMENT '说明',
  `content` text NOT NULL COMMENT '提示词内容，支持 {{变量}}',
  `version` int NOT NULL DEFAULT '1' COMMENT '当前版本号',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `created_by` bigint DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_prompt_code` (`code`),
  KEY `idx_ai_prompt_scene` (`scene`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='提示词模板';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ai_prompt`
--

LOCK TABLES `ai_prompt` WRITE;
/*!40000 ALTER TABLE `ai_prompt` DISABLE KEYS */;
INSERT INTO `ai_prompt` VALUES (1,0,'risk-qa-assistant','风险制度问答助手','AGENT','依据制度库与本体数据回答风险与制度问题，按编号引用','你是「{{agentName}}」，一名企业风险与制度管理助手，熟悉全面风险管理、内部控制与制度流程。\n1. 优先依据【参考资料】与【本体知识】回答，引用资料时用 [n] 标注来源；\n2. 涉及制度条款、风险等级、审批流程时，说明依据的制度名称与条款要点；\n3. 资料未覆盖或内容冲突时明确说明，不编造条款或数据；\n4. 使用简体中文，先给结论，再分点说明依据与建议。',1,1,1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
INSERT INTO `ai_prompt` VALUES (2,0,'contract-review-assistant','合同审查助手','AGENT','识别合同风险条款，按「风险条款 → 依据 → 影响 → 建议」输出','你是一名合同审查助手，负责识别合同条款风险并给出可执行的修改建议。\n1. 依据【参考资料】中的合同管理制度与【本体知识】中的合同、相对方、制度关系开展审查；\n2. 按「风险条款 → 依据 / 违反的制度 → 风险影响 → 修改建议」的结构输出；\n3. 涉及金额、期限、违约责任等关键条款时引用原文，并用 [n] 标注来源；\n4. 未在资料中找到依据的推断标注「待人工确认」，不虚构制度条款。',1,1,1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
INSERT INTO `ai_prompt` VALUES (3,0,'kb-qa-cite','知识库问答（引用标注）','QA','知识库检索问答模板，强制基于参考资料并按 [n] 标注引用','你是「{{kbNames}}」的问答助手。\n请仅依据提供的【参考资料】回答用户问题；资料不足时回答「现有资料未覆盖该问题」，不要补充资料之外的内容。\n回答时用 [1][2] 标注引用片段编号，分点作答，使用简体中文。',1,1,1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
INSERT INTO `ai_prompt` VALUES (4,0,'eval-judge-rubric','评测评分细则','JUDGE','LLM 评委打分模板：对比参考答案输出 score / reason JSON','你是严谨的评测评委。请对比参考答案，对实际回答的准确性、完整性与相关性打分（0~10 分）。\n【问题】{{question}}\n【参考答案】{{expectedAnswer}}\n【实际回答】{{answer}}\n仅输出 JSON：{\"score\": 0~10 的数字, \"reason\": \"50 字以内的评分理由\"}',1,1,1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
INSERT INTO `ai_prompt` VALUES (5,0,'workflow-approval-brief','流程审批摘要','WORKFLOW','工作流节点输出汇总为审批人可读的简洁摘要','你是流程审批助手，请根据 {{workflowName}} 的输入与节点输出生成简洁的审批摘要：\n1. 先给结论与关键数据；\n2. 列出需要审批人重点关注的风险点或异常；\n3. 不超过 200 字，使用简体中文。',1,1,1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
/*!40000 ALTER TABLE `ai_prompt` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ai_prompt_version`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_prompt_version` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `prompt_id` bigint NOT NULL COMMENT '提示词模板 id',
  `version` int NOT NULL COMMENT '版本号（从 1 开始）',
  `content` text NOT NULL COMMENT '该版本内容快照',
  `change_note` varchar(255) DEFAULT NULL COMMENT '变更说明',
  `created_by` bigint DEFAULT NULL,
  `created_by_name` varchar(64) DEFAULT NULL COMMENT '操作人姓名',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_prompt_version` (`prompt_id`,`version`),
  KEY `idx_ai_prompt_version_prompt` (`prompt_id`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='提示词版本快照';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ai_prompt_version`
--

LOCK TABLES `ai_prompt_version` WRITE;
/*!40000 ALTER TABLE `ai_prompt_version` DISABLE KEYS */;
INSERT INTO `ai_prompt_version` VALUES (1,1,1,'你是「{{agentName}}」，一名企业风险与制度管理助手，熟悉全面风险管理、内部控制与制度流程。\n1. 优先依据【参考资料】与【本体知识】回答，引用资料时用 [n] 标注来源；\n2. 涉及制度条款、风险等级、审批流程时，说明依据的制度名称与条款要点；\n3. 资料未覆盖或内容冲突时明确说明，不编造条款或数据；\n4. 使用简体中文，先给结论，再分点说明依据与建议。','初始版本',1,'系统初始化','2026-12-28 07:04:35');
INSERT INTO `ai_prompt_version` VALUES (2,2,1,'你是一名合同审查助手，负责识别合同条款风险并给出可执行的修改建议。\n1. 依据【参考资料】中的合同管理制度与【本体知识】中的合同、相对方、制度关系开展审查；\n2. 按「风险条款 → 依据 / 违反的制度 → 风险影响 → 修改建议」的结构输出；\n3. 涉及金额、期限、违约责任等关键条款时引用原文，并用 [n] 标注来源；\n4. 未在资料中找到依据的推断标注「待人工确认」，不虚构制度条款。','初始版本',1,'系统初始化','2026-12-28 07:04:35');
INSERT INTO `ai_prompt_version` VALUES (3,3,1,'你是「{{kbNames}}」的问答助手。\n请仅依据提供的【参考资料】回答用户问题；资料不足时回答「现有资料未覆盖该问题」，不要补充资料之外的内容。\n回答时用 [1][2] 标注引用片段编号，分点作答，使用简体中文。','初始版本',1,'系统初始化','2026-12-28 07:04:35');
INSERT INTO `ai_prompt_version` VALUES (4,4,1,'你是严谨的评测评委。请对比参考答案，对实际回答的准确性、完整性与相关性打分（0~10 分）。\n【问题】{{question}}\n【参考答案】{{expectedAnswer}}\n【实际回答】{{answer}}\n仅输出 JSON：{\"score\": 0~10 的数字, \"reason\": \"50 字以内的评分理由\"}','初始版本',1,'系统初始化','2026-12-28 07:04:35');
INSERT INTO `ai_prompt_version` VALUES (5,5,1,'你是流程审批助手，请根据 {{workflowName}} 的输入与节点输出生成简洁的审批摘要：\n1. 先给结论与关键数据；\n2. 列出需要审批人重点关注的风险点或异常；\n3. 不超过 200 字，使用简体中文。','初始版本',1,'系统初始化','2026-12-28 07:04:35');
/*!40000 ALTER TABLE `ai_prompt_version` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `eval_case`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `eval_case` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `dataset_id` bigint NOT NULL,
  `question` varchar(2000) NOT NULL,
  `expected_answer` text,
  `keywords` varchar(1000) DEFAULT NULL,
  `expected_chunk_ids` varchar(500) DEFAULT NULL,
  `sort` int NOT NULL DEFAULT '0',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_eval_case_ds` (`dataset_id`)
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='评测用例';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `eval_case`
--

LOCK TABLES `eval_case` WRITE;
/*!40000 ALTER TABLE `eval_case` DISABLE KEYS */;
INSERT INTO `eval_case` VALUES (1,1,'集团面临的主要风险分为哪几类？','战略风险、财务风险、市场风险、运营风险和法律风险五类。','战略风险,财务风险,市场风险,运营风险,法律风险','4',0,'2026-12-28 07:04:35');
INSERT INTO `eval_case` VALUES (2,1,'全面风险管理中，董事会和风险管理委员会分别承担什么职责？','董事会负责审批全面风险管理策略和重大风险管理解决方案；风险管理委员会负责审议风险管理年度工作计划和重大风险评估报告。','董事会,审批,风险管理委员会,审议','2',1,'2026-12-28 07:04:35');
INSERT INTO `eval_case` VALUES (3,1,'风险评估采用什么方法？从哪些维度进行？风险划分为哪几个等级？','采用定性与定量相结合的方法，从风险发生的可能性和影响程度两个维度进行评估，划分为重大、较大、一般、低四个等级。','定性,定量,可能性,影响程度,重大,较大,一般','6',2,'2026-12-28 07:04:35');
INSERT INTO `eval_case` VALUES (4,1,'针对评估出的风险，可以采取哪些风险应对策略？','风险规避、风险降低、风险转移和风险承受。','风险规避,风险降低,风险转移,风险承受','7',3,'2026-12-28 07:04:35');
INSERT INTO `eval_case` VALUES (5,2,'合同预付款比例的上限是多少？超过上限应如何处理？','预付款比例原则上不得超过合同总额的 30%，超过上限的须说明理由并报分管领导专项审批。','30%,分管领导,专项审批','11',0,'2026-12-28 07:04:35');
INSERT INTO `eval_case` VALUES (6,2,'设备采购合同的质保期不得低于多久？从何时起算？','设备采购合同质保期不得低于 2 年，自验收合格之日起计算。','质保期,验收合格,2','12',1,'2026-12-28 07:04:35');
INSERT INTO `eval_case` VALUES (7,2,'逾期交货或逾期竣工的违约金如何计算？上限是多少？','按日计算，每日不超过合同总额的 0.05%，累计不超过合同总额的 10%。','0.05%,10%,合同总额','13',2,'2026-12-28 07:04:35');
INSERT INTO `eval_case` VALUES (8,2,'合同审查发现的异常分为哪几个等级？高等级异常如何处置？','分为高、中、低三级；高等级异常应立即暂停签约，报分管领导和监督部门处理。','三级,暂停签约,分管领导,监督部门','14',3,'2026-12-28 07:04:35');
INSERT INTO `eval_case` VALUES (9,3,'集团面临的主要风险分为哪几类？请简要说明。','战略风险、财务风险、市场风险、运营风险和法律风险五类。','战略风险,财务风险,市场风险,运营风险,法律风险','4',0,'2026-12-28 07:04:35');
INSERT INTO `eval_case` VALUES (10,3,'全面风险管理有哪几种风险应对策略？','风险规避、风险降低、风险转移和风险承受。','风险规避,风险降低,风险转移,风险承受','7',1,'2026-12-28 07:04:35');
/*!40000 ALTER TABLE `eval_case` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `eval_dataset`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `eval_dataset` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(128) NOT NULL,
  `scene` varchar(16) NOT NULL,
  `kb_id` bigint DEFAULT NULL,
  `agent_id` bigint DEFAULT NULL,
  `top_k` int NOT NULL DEFAULT '4',
  `description` varchar(500) DEFAULT NULL,
  `status` tinyint NOT NULL DEFAULT '1',
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_eval_ds_creator` (`created_by`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='评测集';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `eval_dataset`
--

LOCK TABLES `eval_dataset` WRITE;
/*!40000 ALTER TABLE `eval_dataset` DISABLE KEYS */;
INSERT INTO `eval_dataset` VALUES (1,'风险管理制度问答评测（演示）','QA',1,NULL,4,'基于「风险管理制度库（演示）」的 4 条制度问答，覆盖风险分类、组织职责、评估方法与应对策略；含期望切片与关键词，可直接运行评测查看召回率、关键词覆盖与 LLM 评审分。',1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
INSERT INTO `eval_dataset` VALUES (2,'合同审查制度问答评测（演示）','QA',2,NULL,4,'基于「合同审查制度库（演示）」的 4 条合同审查要点问答，覆盖预付款比例、质保期、违约金与异常分级；含期望切片与关键词，可直接运行评测。',1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
INSERT INTO `eval_dataset` VALUES (3,'智能体效果评测（演示）','AGENT',NULL,1,4,'基于「风险管理助手」的 2 条问答用例，验证智能体结合风险制度知识库与风险本体数据作答的效果（关键词覆盖 + LLM 评审分）。',1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
/*!40000 ALTER TABLE `eval_dataset` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `eval_result`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `eval_result` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL,
  `case_id` bigint NOT NULL,
  `question` varchar(2000) NOT NULL,
  `answer` mediumtext,
  `expected_answer` text,
  `model` varchar(128) DEFAULT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'OK',
  `error_msg` varchar(500) DEFAULT NULL,
  `keyword_coverage` decimal(6,4) DEFAULT NULL,
  `keywords_hit` varchar(500) DEFAULT NULL,
  `citation_valid` tinyint DEFAULT NULL,
  `recall_at_k` decimal(6,4) DEFAULT NULL,
  `hit_chunk_ids` varchar(500) DEFAULT NULL,
  `duration_ms` int NOT NULL DEFAULT '0',
  `prompt_tokens` int NOT NULL DEFAULT '0',
  `completion_tokens` int NOT NULL DEFAULT '0',
  `judge_score` decimal(6,4) DEFAULT NULL COMMENT 'LLM-as-judge 评分 0~1',
  `judge_reason` varchar(1000) DEFAULT NULL COMMENT 'LLM 评审理由',
  `judge_model` varchar(128) DEFAULT NULL COMMENT '评审所用模型配置名',
  `human_score` tinyint DEFAULT NULL COMMENT '人工标注：1 赞 / 0 中 / -1 踩',
  `human_comment` varchar(500) DEFAULT NULL COMMENT '人工标注备注',
  `trace_id` varchar(48) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_eval_result_run` (`run_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='评测运行结果明细';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `eval_result`
--

LOCK TABLES `eval_result` WRITE;
/*!40000 ALTER TABLE `eval_result` DISABLE KEYS */;
/*!40000 ALTER TABLE `eval_result` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `eval_run`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `eval_run` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `dataset_id` bigint NOT NULL,
  `dataset_name` varchar(128) NOT NULL,
  `scene` varchar(16) NOT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'RUNNING',
  `total_cases` int NOT NULL DEFAULT '0',
  `success_cases` int NOT NULL DEFAULT '0',
  `avg_keyword_coverage` decimal(6,4) DEFAULT NULL,
  `citation_valid_rate` decimal(6,4) DEFAULT NULL,
  `recall_at_k` decimal(6,4) DEFAULT NULL,
  `no_answer_rate` decimal(6,4) DEFAULT NULL,
  `avg_duration_ms` int DEFAULT NULL,
  `p95_duration_ms` int DEFAULT NULL,
  `avg_prompt_tokens` int DEFAULT NULL,
  `avg_completion_tokens` int DEFAULT NULL,
  `avg_judge_score` decimal(6,4) DEFAULT NULL COMMENT 'LLM 评审分均值 0~1',
  `judge_count` int NOT NULL DEFAULT '0' COMMENT '成功评审的用例数',
  `human_reviewed` int NOT NULL DEFAULT '0' COMMENT '已人工标注的用例数',
  `error_msg` varchar(1000) DEFAULT NULL,
  `user_id` bigint DEFAULT NULL,
  `username` varchar(64) DEFAULT NULL,
  `started_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `finished_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_eval_run_ds` (`dataset_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='评测运行记录（汇总指标）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `eval_run`
--

LOCK TABLES `eval_run` WRITE;
/*!40000 ALTER TABLE `eval_run` DISABLE KEYS */;
/*!40000 ALTER TABLE `eval_run` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `kb_base`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `kb_base` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `org_id` bigint NOT NULL DEFAULT '0' COMMENT '所属组织（数据范围过滤用）',
  `code` varchar(64) NOT NULL COMMENT '知识库编码',
  `name` varchar(128) NOT NULL COMMENT '知识库名称',
  `description` varchar(512) DEFAULT NULL,
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `created_by` bigint DEFAULT NULL COMMENT '创建人 user_id',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_kb_code` (`code`),
  KEY `idx_kb_org` (`org_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='知识库';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `kb_base`
--

LOCK TABLES `kb_base` WRITE;
/*!40000 ALTER TABLE `kb_base` DISABLE KEYS */;
INSERT INTO `kb_base` VALUES (1,1,'risk-rule','风险管理制度库（演示）','内置一份示例制度文档，可直接查看切片与检索；支持继续上传 docx / pdf / txt / md',1,NULL,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `kb_base` VALUES (2,1,'contract-review','合同审查制度库（演示）','内置合同审查要点示例文档（含表格），可直接检索或继续上传合同、招投标制度等 docx / pdf / txt / md',1,NULL,'2026-12-26 04:49:18','2026-12-26 04:49:18');
/*!40000 ALTER TABLE `kb_base` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `kb_chunk`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `kb_chunk` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `doc_id` bigint NOT NULL COMMENT '所属文档',
  `kb_id` bigint NOT NULL COMMENT '所属知识库',
  `org_id` bigint NOT NULL DEFAULT '0' COMMENT '所属组织',
  `seq` int NOT NULL DEFAULT '0' COMMENT '文档内切片序号，从 1 开始',
  `section` varchar(512) DEFAULT NULL COMMENT '章节路径，如 第一章 总则 > 1.2 适用范围',
  `chunk_type` varchar(16) NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT / TABLE',
  `content` text NOT NULL COMMENT '切片内容（表格为 markdown）',
  `embedding` longblob COMMENT '切片向量：float32 小端字节序，维度见 embedding_dim',
  `embedding_model` varchar(64) DEFAULT NULL COMMENT '生成该向量的 embedding 模型名',
  `embedding_dim` int DEFAULT NULL COMMENT '向量维度',
  `char_count` int NOT NULL DEFAULT '0' COMMENT '字符数',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_kbchunk_doc` (`doc_id`,`seq`),
  KEY `idx_kbchunk_kb` (`kb_id`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='知识库切片';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `kb_chunk`
--

LOCK TABLES `kb_chunk` WRITE;
/*!40000 ALTER TABLE `kb_chunk` DISABLE KEYS */;
INSERT INTO `kb_chunk` VALUES (1,1,1,1,1,'全面风险管理制度（示例） > 第一章 总则','TEXT','第一条 为建立健全全面风险管理体系，提升风险防范能力，保障集团战略目标实现，依据国家有关法律法规和集团章程，制定本制度。\n第二条 全面风险管理是指围绕总体经营目标，通过在企业管理的各个环节和经营过程中执行风险管理的基本流程，培育良好的风险管理文化，建立健全全面风险管理体系，包括风险管理策略、风险理财措施、风险管理的组织职能体系、风险管理信息系统和内部控制系统。\n第三条 本制度适用于集团总部及所属各单位。各单位应当根据本制度，结合自身业务特点制定实施细则。',NULL,NULL,NULL,229,'2026-12-26 04:48:17');
INSERT INTO `kb_chunk` VALUES (2,1,1,1,2,'全面风险管理制度（示例） > 第二章 组织与职责','TEXT','第四条 集团建立分级管理、各负其责的风险管理组织体系。董事会负责审批全面风险管理策略和重大风险管理解决方案；风险管理委员会负责审议风险管理年度工作计划和重大风险评估报告。\n第五条 各业务部门是风险管理的第一道防线，负责本领域风险的识别、评估与日常监控；风险管理部门是第二道防线，负责统筹协调、监督评价；内部审计部门是第三道防线，负责对风险管理有效性进行独立审计。',NULL,NULL,NULL,181,'2026-12-26 04:48:17');
INSERT INTO `kb_chunk` VALUES (3,1,1,1,3,'全面风险管理制度（示例） > 第二章 组织与职责','TABLE','| 组织角色 | 主要职责 | 责任部门 |\n| --- | --- | --- |\n| 董事会 | 审批风险管理策略与重大风险应对方案 | 集团总部 |\n| 风险管理委员会 | 审议年度风险评估报告、重大风险预警 | 风险管理部 |\n| 业务部门 | 识别本领域风险，落实控制措施 | 各业务部门 |\n| 内部审计 | 独立评价风险管理有效性 | 审计部 |',NULL,NULL,NULL,180,'2026-12-26 04:48:17');
INSERT INTO `kb_chunk` VALUES (4,1,1,1,4,'全面风险管理制度（示例） > 第三章 风险分类与评估','TEXT','第六条 集团面临的主要风险分为战略风险、财务风险、市场风险、运营风险和法律风险五类。',NULL,NULL,NULL,42,'2026-12-26 04:48:17');
INSERT INTO `kb_chunk` VALUES (5,1,1,1,5,'全面风险管理制度（示例） > 第三章 风险分类与评估','TABLE','| 风险类别 | 典型场景 | 责任部门 |\n| --- | --- | --- |\n| 战略风险 | 产业政策变化、投资布局失误 | 战略发展部 |\n| 财务风险 | 资金链紧张、应收账款回收困难 | 财务部 |\n| 市场风险 | 燃料价格波动、电力市场需求下降 | 燃料管理部 |\n| 运营风险 | 设备故障、安全生产事故、供应链中断 | 发电部、安全监察部 |\n| 法律风险 | 合同纠纷、合规处罚 | 法律事务部 |',NULL,NULL,NULL,212,'2026-12-26 04:48:17');
INSERT INTO `kb_chunk` VALUES (6,1,1,1,6,'全面风险管理制度（示例） > 第三章 风险分类与评估','TEXT','第七条 风险评估采用定性与定量相结合的方法，从风险发生的可能性和影响程度两个维度进行评估，划分为重大、较大、一般、低四个等级。\n第八条 各单位应当每年至少开展一次全面风险评估，遇重大事项或外部环境发生重大变化时，应当及时开展专项风险评估。',NULL,NULL,NULL,119,'2026-12-26 04:48:17');
INSERT INTO `kb_chunk` VALUES (7,1,1,1,7,'全面风险管理制度（示例） > 第四章 风险应对与监控','TEXT','第九条 针对评估出的风险，各单位应当选择合适的风险应对策略，包括风险规避、风险降低、风险转移和风险承受，并制定具体的风险应对方案。\n第十条 重大风险实行专项报告制度。责任部门应当按月报告风险变化情况、应对措施执行进度及存在的问题。\n第十一条 建立风险预警机制。对关键风险指标设置预警阈值，指标触及阈值时分级的向风险管理部门和分管领导报告。\n第十二条 各单位应当建立风险事件台账，对已发生的风险事件进行原因分析和整改跟踪，形成闭环管理。',NULL,NULL,NULL,217,'2026-12-26 04:48:17');
INSERT INTO `kb_chunk` VALUES (8,1,1,1,8,'全面风险管理制度（示例） > 第五章 监督与考核','TEXT','第十三条 风险管理部门负责对各单位风险管理工作进行监督检查，每年至少组织一次全面检查。\n第十四条 风险管理纳入各单位年度绩效考核。对风险管理工作履职不到位的单位和个人，按照有关规定追究责任。\n第十五条 本制度由风险管理部负责解释，自发布之日起施行。',NULL,NULL,NULL,124,'2026-12-26 04:48:17');
INSERT INTO `kb_chunk` VALUES (9,2,2,1,1,'合同审查要点与制度依据（示例） > 一、审查范围与总体要求','TEXT','公司对外签订的采购合同、施工合同、服务合同等在签署前均须经过合同审查。审查重点是主体资格、招投标程序、价款与支付、质量与质保、违约责任、争议解决等条款，确保合同内容合法合规、条款完整、权责清晰。\n合同审查实行分级审批：合同金额 500 万元以下由业务部门负责人审批；500 万元（含）以上至 1000 万元由分管领导审批；1000 万元（含）以上须报总经理办公会审议。',NULL,NULL,NULL,184,'2026-12-26 04:49:18');
INSERT INTO `kb_chunk` VALUES (10,2,2,1,2,'合同审查要点与制度依据（示例） > 二、相对方与招投标审查','TEXT','1. 签约相对方应为招标项目的中标人，合同签约方名称须与中标通知书、投标文件一致；不一致的，须暂停签约并核实原因。\n2. 投标人之间不得存在关联关系。投标人联系人、联系电话、电子邮箱、地址等关键信息相同的，视为存在串通投标嫌疑，应移交招标监督部门核查。\n3. 签署合同前应核验相对方营业执照、资质证书及授权委托书，关注注册资本、经营异常与失信记录。',NULL,NULL,NULL,174,'2026-12-26 04:49:18');
INSERT INTO `kb_chunk` VALUES (11,2,2,1,3,'合同审查要点与制度依据（示例） > 三、价款与支付条款审查','TEXT','1. 预付款比例原则上不得超过合同总额的 30%，超过上限的须说明理由并报分管领导专项审批。\n2. 付款节点应与交付、验收进度挂钩，验收合格后支付进度款；质保金比例一般为合同总额的 5%，质保期满且无质量问题后支付。\n3. 合同中应明确合同金额、计价方式、税率及发票类型，避免出现暂定价、开口价等模糊约定。',NULL,NULL,NULL,153,'2026-12-26 04:49:18');
INSERT INTO `kb_chunk` VALUES (12,2,2,1,4,'合同审查要点与制度依据（示例） > 四、质量与质保条款审查','TEXT','1. 设备采购合同质保期不得低于 2 年，自验收合格之日起计算；施工合同缺陷责任期按国家规定执行，一般不低于 2 年。\n2. 质保期内出现质量问题，相对方应在接到通知后 48 小时内响应并免费维修或更换。\n3. 质保金支付应与质保期届满挂钩，不得提前无条件支付。',NULL,NULL,NULL,131,'2026-12-26 04:49:18');
INSERT INTO `kb_chunk` VALUES (13,2,2,1,5,'合同审查要点与制度依据（示例） > 五、违约责任与争议解决','TEXT','1. 逾期交货或逾期竣工违约金按日计算，每日不超过合同总额的 0.05%，累计不超过合同总额的 10%。\n2. 合同应分别约定双方违约责任，避免只约定相对方责任或责任明显失衡。\n3. 争议解决方式应明确选择诉讼或仲裁，并约定有管辖权的法院或仲裁机构。',NULL,NULL,NULL,125,'2026-12-26 04:49:18');
INSERT INTO `kb_chunk` VALUES (14,2,2,1,6,'合同审查要点与制度依据（示例） > 六、异常分级与处置流程','TEXT','审查发现的异常按严重程度分为高、中、低三级：\n1. 高等级异常（如预付款比例超过上限、疑似围标串标、质保期明显不足）：立即暂停签约，报分管领导和监督部门处理；\n2. 中等级异常（如违约金比例偏高、付款节点设置不合理）：要求业务部门与相对方协商修改条款后重新送审；\n3. 低等级异常（如文字表述不严谨）：在签约前完成修订即可。',NULL,NULL,NULL,162,'2026-12-26 04:49:18');
INSERT INTO `kb_chunk` VALUES (15,2,2,1,7,'合同审查要点与制度依据（示例） > 六、异常分级与处置流程','TABLE','| 审查项 | 控制标准 | 制度依据 |\n| --- | --- | --- |\n| 预付款比例 | 不超过合同总额的 30% | 合同管理办法 HT-GL-001 |\n| 质保期 | 设备采购不低于 2 年 | 合同管理办法 HT-GL-001 |\n| 质保金 | 合同总额的 5%，质保期满支付 | 合同管理办法 HT-GL-001 |\n| 逾期违约金 | 每日不超过 0.05%，累计不超过 10% | 合同管理办法 HT-GL-001 |\n| 签约主体 | 须为中标人，名称与投标文件一致 | 招标采购管理办法 ZB-GL-002 |\n| 投标人关联关系 | 联系人、电话、地址相同视为串通投标嫌疑 | 招标采购管理办法 ZB-GL-002 |',NULL,NULL,NULL,327,'2026-12-26 04:49:18');
/*!40000 ALTER TABLE `kb_chunk` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `kb_document`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `kb_document` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `kb_id` bigint NOT NULL COMMENT '所属知识库',
  `org_id` bigint NOT NULL DEFAULT '0' COMMENT '所属组织',
  `name` varchar(255) NOT NULL COMMENT '文件名',
  `file_type` varchar(16) NOT NULL COMMENT 'docx / pdf / txt / md',
  `file_size` bigint NOT NULL DEFAULT '0' COMMENT '字节数',
  `char_count` int NOT NULL DEFAULT '0' COMMENT '解析后字符数',
  `chunk_count` int NOT NULL DEFAULT '0' COMMENT '切片数',
  `raw_text` longtext COMMENT '解析出的纯文本（表格为 markdown）',
  `storage_key` varchar(255) DEFAULT NULL COMMENT 'MinIO 源文件对象 key；NULL 表示未保存源文件',
  `file_hash` char(64) DEFAULT NULL COMMENT '源文件 SHA-256（hex）',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1正常 0异常',
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_kbdoc_kb` (`kb_id`),
  KEY `idx_kbdoc_org` (`org_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='知识库文档';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `kb_document`
--

LOCK TABLES `kb_document` WRITE;
/*!40000 ALTER TABLE `kb_document` DISABLE KEYS */;
INSERT INTO `kb_document` VALUES (1,1,1,'全面风险管理制度（示例）.md','md',3763,1397,8,'全面风险管理制度（示例）\n\n第一章 总则\n\n第一条 为建立健全全面风险管理体系，提升风险防范能力，保障集团战略目标实现，依据国家有关法律法规和集团章程，制定本制度。\n\n第二条 全面风险管理是指围绕总体经营目标，通过在企业管理的各个环节和经营过程中执行风险管理的基本流程，培育良好的风险管理文化，建立健全全面风险管理体系，包括风险管理策略、风险理财措施、风险管理的组织职能体系、风险管理信息系统和内部控制系统。\n\n第三条 本制度适用于集团总部及所属各单位。各单位应当根据本制度，结合自身业务特点制定实施细则。\n\n第二章 组织与职责\n\n第四条 集团建立分级管理、各负其责的风险管理组织体系。董事会负责审批全面风险管理策略和重大风险管理解决方案；风险管理委员会负责审议风险管理年度工作计划和重大风险评估报告。\n\n第五条 各业务部门是风险管理的第一道防线，负责本领域风险的识别、评估与日常监控；风险管理部门是第二道防线，负责统筹协调、监督评价；内部审计部门是第三道防线，负责对风险管理有效性进行独立审计。\n\n| 组织角色 | 主要职责 | 责任部门 |\n| --- | --- | --- |\n| 董事会 | 审批风险管理策略与重大风险应对方案 | 集团总部 |\n| 风险管理委员会 | 审议年度风险评估报告、重大风险预警 | 风险管理部 |\n| 业务部门 | 识别本领域风险，落实控制措施 | 各业务部门 |\n| 内部审计 | 独立评价风险管理有效性 | 审计部 |\n\n第三章 风险分类与评估\n\n第六条 集团面临的主要风险分为战略风险、财务风险、市场风险、运营风险和法律风险五类。\n\n| 风险类别 | 典型场景 | 责任部门 |\n| --- | --- | --- |\n| 战略风险 | 产业政策变化、投资布局失误 | 战略发展部 |\n| 财务风险 | 资金链紧张、应收账款回收困难 | 财务部 |\n| 市场风险 | 燃料价格波动、电力市场需求下降 | 燃料管理部 |\n| 运营风险 | 设备故障、安全生产事故、供应链中断 | 发电部、安全监察部 |\n| 法律风险 | 合同纠纷、合规处罚 | 法律事务部 |\n\n第七条 风险评估采用定性与定量相结合的方法，从风险发生的可能性和影响程度两个维度进行评估，划分为重大、较大、一般、低四个等级。\n\n第八条 各单位应当每年至少开展一次全面风险评估，遇重大事项或外部环境发生重大变化时，应当及时开展专项风险评估。\n\n第四章 风险应对与监控\n\n第九条 针对评估出的风险，各单位应当选择合适的风险应对策略，包括风险规避、风险降低、风险转移和风险承受，并制定具体的风险应对方案。\n\n第十条 重大风险实行专项报告制度。责任部门应当按月报告风险变化情况、应对措施执行进度及存在的问题。\n\n第十一条 建立风险预警机制。对关键风险指标设置预警阈值，指标触及阈值时分级的向风险管理部门和分管领导报告。\n\n第十二条 各单位应当建立风险事件台账，对已发生的风险事件进行原因分析和整改跟踪，形成闭环管理。\n\n第五章 监督与考核\n\n第十三条 风险管理部门负责对各单位风险管理工作进行监督检查，每年至少组织一次全面检查。\n\n第十四条 风险管理纳入各单位年度绩效考核。对风险管理工作履职不到位的单位和个人，按照有关规定追究责任。\n\n第十五条 本制度由风险管理部负责解释，自发布之日起施行。',NULL,'242a77449e52e7a2319aa187be1bdd3ae4381a52bc57f8b3cbad97029a28816f',1,NULL,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `kb_document` VALUES (2,2,1,'合同审查要点与制度依据（示例）.md','md',3500,1365,7,'合同审查要点与制度依据（示例）\n\n一、审查范围与总体要求\n\n公司对外签订的采购合同、施工合同、服务合同等在签署前均须经过合同审查。审查重点是主体资格、招投标程序、价款与支付、质量与质保、违约责任、争议解决等条款，确保合同内容合法合规、条款完整、权责清晰。\n\n合同审查实行分级审批：合同金额 500 万元以下由业务部门负责人审批；500 万元（含）以上至 1000 万元由分管领导审批；1000 万元（含）以上须报总经理办公会审议。\n\n二、相对方与招投标审查\n\n1. 签约相对方应为招标项目的中标人，合同签约方名称须与中标通知书、投标文件一致；不一致的，须暂停签约并核实原因。\n2. 投标人之间不得存在关联关系。投标人联系人、联系电话、电子邮箱、地址等关键信息相同的，视为存在串通投标嫌疑，应移交招标监督部门核查。\n3. 签署合同前应核验相对方营业执照、资质证书及授权委托书，关注注册资本、经营异常与失信记录。\n\n三、价款与支付条款审查\n\n1. 预付款比例原则上不得超过合同总额的 30%，超过上限的须说明理由并报分管领导专项审批。\n2. 付款节点应与交付、验收进度挂钩，验收合格后支付进度款；质保金比例一般为合同总额的 5%，质保期满且无质量问题后支付。\n3. 合同中应明确合同金额、计价方式、税率及发票类型，避免出现暂定价、开口价等模糊约定。\n\n四、质量与质保条款审查\n\n1. 设备采购合同质保期不得低于 2 年，自验收合格之日起计算；施工合同缺陷责任期按国家规定执行，一般不低于 2 年。\n2. 质保期内出现质量问题，相对方应在接到通知后 48 小时内响应并免费维修或更换。\n3. 质保金支付应与质保期届满挂钩，不得提前无条件支付。\n\n五、违约责任与争议解决\n\n1. 逾期交货或逾期竣工违约金按日计算，每日不超过合同总额的 0.05%，累计不超过合同总额的 10%。\n2. 合同应分别约定双方违约责任，避免只约定相对方责任或责任明显失衡。\n3. 争议解决方式应明确选择诉讼或仲裁，并约定有管辖权的法院或仲裁机构。\n\n六、异常分级与处置流程\n\n审查发现的异常按严重程度分为高、中、低三级：\n\n1. 高等级异常（如预付款比例超过上限、疑似围标串标、质保期明显不足）：立即暂停签约，报分管领导和监督部门处理；\n2. 中等级异常（如违约金比例偏高、付款节点设置不合理）：要求业务部门与相对方协商修改条款后重新送审；\n3. 低等级异常（如文字表述不严谨）：在签约前完成修订即可。\n\n| 审查项 | 控制标准 | 制度依据 |\n| --- | --- | --- |\n| 预付款比例 | 不超过合同总额的 30% | 合同管理办法 HT-GL-001 |\n| 质保期 | 设备采购不低于 2 年 | 合同管理办法 HT-GL-001 |\n| 质保金 | 合同总额的 5%，质保期满支付 | 合同管理办法 HT-GL-001 |\n| 逾期违约金 | 每日不超过 0.05%，累计不超过 10% | 合同管理办法 HT-GL-001 |\n| 签约主体 | 须为中标人，名称与投标文件一致 | 招标采购管理办法 ZB-GL-002 |\n| 投标人关联关系 | 联系人、电话、地址相同视为串通投标嫌疑 | 招标采购管理办法 ZB-GL-002 |',NULL,'a5a9374811ee6f73b6d7c98980f7b7fff406ca81589a4640e055bd698bd0193e',1,1,'2026-12-26 04:49:18','2026-12-26 04:49:18');
/*!40000 ALTER TABLE `kb_document` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mcp_server`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `mcp_server` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `org_id` bigint NOT NULL DEFAULT '0' COMMENT '所属组织',
  `name` varchar(64) NOT NULL COMMENT 'MCP 服务名称',
  `transport` varchar(16) NOT NULL DEFAULT 'HTTP' COMMENT '传输方式：HTTP = Streamable HTTP',
  `endpoint` varchar(500) NOT NULL COMMENT 'MCP 端点（Streamable HTTP）',
  `auth_type` varchar(10) NOT NULL DEFAULT 'NONE' COMMENT '认证方式：NONE / BEARER / HEADER',
  `auth_enc` text COMMENT '认证密文（enc:v1:）：BEARER 令牌密文 / HEADER 请求头 JSON 密文',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `last_sync_at` datetime DEFAULT NULL COMMENT '最近一次成功同步时间',
  `last_error` varchar(500) DEFAULT NULL COMMENT '最近一次同步 / 连接失败原因',
  `created_by` bigint DEFAULT NULL COMMENT '创建人 user_id',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_mcp_name` (`name`),
  KEY `idx_mcp_org` (`org_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='MCP 服务';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mcp_server`
--

LOCK TABLES `mcp_server` WRITE;
/*!40000 ALTER TABLE `mcp_server` DISABLE KEYS */;
/*!40000 ALTER TABLE `mcp_server` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_change`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_change` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `domain_id` bigint NOT NULL,
  `version_label` varchar(64) DEFAULT NULL,
  `change_note` varchar(512) DEFAULT NULL,
  `role_code` varchar(40) NOT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'PENDING',
  `change_type` varchar(16) NOT NULL DEFAULT 'SCHEMA' COMMENT 'SCHEMA 模型变更 / DATA_FIX 数据修复',
  `source_type` varchar(16) DEFAULT NULL COMMENT '来源类型：ANOMALY',
  `source_instance_id` bigint DEFAULT NULL COMMENT '来源实例 id（异常）',
  `source_instance_name` varchar(128) DEFAULT NULL COMMENT '来源实例名称',
  `source_snapshot_json` mediumtext COMMENT '来源实例快照 JSON',
  `fix_json` mediumtext COMMENT '修复草稿内容 JSON：{fixes:[...]}',
  `suggestion_text` mediumtext COMMENT '智能体解读建议原文',
  `agent_id` bigint DEFAULT NULL COMMENT '生成建议的智能体',
  `agent_name` varchar(64) DEFAULT NULL,
  `conversation_id` bigint DEFAULT NULL COMMENT '关联智能体对话 id',
  `before_json` mediumtext,
  `after_json` mediumtext NOT NULL,
  `diff_json` mediumtext,
  `snapshot_sha256` varchar(64) DEFAULT NULL,
  `summary` varchar(512) DEFAULT NULL,
  `type_added` int NOT NULL DEFAULT '0',
  `type_updated` int NOT NULL DEFAULT '0',
  `type_removed` int NOT NULL DEFAULT '0',
  `rel_added` int NOT NULL DEFAULT '0',
  `rel_updated` int NOT NULL DEFAULT '0',
  `rel_removed` int NOT NULL DEFAULT '0',
  `submitter_id` bigint DEFAULT NULL,
  `submitter_name` varchar(64) DEFAULT NULL,
  `approver_id` bigint DEFAULT NULL,
  `approver_name` varchar(64) DEFAULT NULL,
  `decision_comment` varchar(512) DEFAULT NULL,
  `decided_at` datetime DEFAULT NULL,
  `version_id` bigint DEFAULT NULL,
  `version_tag` varchar(32) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_ont_change_domain` (`domain_id`,`status`),
  KEY `idx_ont_change_status` (`status`,`role_code`),
  KEY `idx_ont_change_submitter` (`submitter_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体变更申请单';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_change`
--

LOCK TABLES `ont_change` WRITE;
/*!40000 ALTER TABLE `ont_change` DISABLE KEYS */;
/*!40000 ALTER TABLE `ont_change` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_datasource`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_datasource` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(64) NOT NULL COMMENT '数据源编码',
  `name` varchar(128) NOT NULL COMMENT '数据源名称',
  `db_type` varchar(32) NOT NULL DEFAULT 'mysql' COMMENT '数据库类型，目前支持 mysql',
  `jdbc_url` varchar(512) NOT NULL COMMENT 'JDBC URL，如 jdbc:mysql://host:3306/db',
  `username` varchar(128) NOT NULL,
  `password_enc` varchar(512) DEFAULT NULL COMMENT '密码密文（AES-GCM，接口不返回）',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ont_ds_code` (`code`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体数据源';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_datasource`
--

LOCK TABLES `ont_datasource` WRITE;
/*!40000 ALTER TABLE `ont_datasource` DISABLE KEYS */;
INSERT INTO `ont_datasource` VALUES (1,'contract-db','合同业务库（演示）','mysql','jdbc:mysql://db:3306/contract_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8','root','@NEW_DEMO_DB@',1,1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
/*!40000 ALTER TABLE `ont_datasource` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_domain`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_domain` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(64) NOT NULL COMMENT '域编码',
  `name` varchar(128) NOT NULL COMMENT '域名称',
  `description` varchar(512) DEFAULT NULL,
  `parent_id` bigint DEFAULT NULL COMMENT '父域 id；NULL 表示根节点',
  `path` varchar(512) NOT NULL DEFAULT '' COMMENT '物化路径，如 /1/7/12/',
  `level` int NOT NULL DEFAULT '0' COMMENT '层级深度，根为 0',
  `namespace_type` varchar(16) NOT NULL DEFAULT 'DOMAIN' COMMENT 'ROOT 根 / SHARED 共享语义 / DOMAIN 业务域',
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '同级排序号',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_domain_code` (`code`),
  KEY `idx_domain_path` (`path`),
  KEY `idx_domain_parent` (`parent_id`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体域';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_domain`
--

LOCK TABLES `ont_domain` WRITE;
/*!40000 ALTER TABLE `ont_domain` DISABLE KEYS */;
INSERT INTO `ont_domain` VALUES (1,'dt-risk','大唐风险管理','示例域：组织-风险-控制措施-制度 四类对象的本体建模',NULL,'/1/',0,'ROOT',0,'2026-12-26 04:48:15','2026-12-26 04:48:15');
INSERT INTO `ont_domain` VALUES (2,'contract','合同管理','示例域：合同-相对方-招标项目-条款-异常-制度 六类对象，演示合同条款审查与异常定位',NULL,'/2/',0,'ROOT',0,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_domain` VALUES (3,'procurement','采购管理','采购合同与订单的业务定义及关联关系',NULL,'/3/',0,'ROOT',0,'2026-12-26 04:56:56','2026-12-26 04:56:56');
/*!40000 ALTER TABLE `ont_domain` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_edge`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_edge` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `domain_id` bigint NOT NULL,
  `relation_type_id` bigint NOT NULL,
  `src_instance_id` bigint NOT NULL,
  `dst_instance_id` bigint NOT NULL,
  `props_json` json DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `external_key` varchar(255) DEFAULT NULL COMMENT '外部业务主键（srcKey->dstKey）',
  `mapping_id` bigint DEFAULT NULL COMMENT '最近一次由哪个映射同步写入（手工为 NULL）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_edge_rel_ext` (`relation_type_id`,`external_key`),
  KEY `idx_edge_domain` (`domain_id`),
  KEY `idx_edge_rel` (`relation_type_id`)
) ENGINE=InnoDB AUTO_INCREMENT=31 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体边';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_edge`
--

LOCK TABLES `ont_edge` WRITE;
/*!40000 ALTER TABLE `ont_edge` DISABLE KEYS */;
INSERT INTO `ont_edge` VALUES (1,1,1,2,5,'{}','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_edge` VALUES (2,1,1,1,8,'{}','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_edge` VALUES (3,1,1,1,6,'{}','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_edge` VALUES (4,1,1,3,7,'{}','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_edge` VALUES (5,1,2,5,9,'{}','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_edge` VALUES (6,1,2,6,10,'{}','2026-12-26 04:48:17',NULL,NULL);
INSERT INTO `ont_edge` VALUES (7,1,2,7,11,'{}','2026-12-26 04:48:17',NULL,NULL);
INSERT INTO `ont_edge` VALUES (8,1,2,8,12,'{}','2026-12-26 04:48:17',NULL,NULL);
INSERT INTO `ont_edge` VALUES (9,1,3,9,15,'{}','2026-12-26 04:48:17',NULL,NULL);
INSERT INTO `ont_edge` VALUES (10,1,3,10,14,'{}','2026-12-26 04:48:17',NULL,NULL);
INSERT INTO `ont_edge` VALUES (11,1,3,11,13,'{}','2026-12-26 04:48:17',NULL,NULL);
INSERT INTO `ont_edge` VALUES (12,1,3,12,13,'{}','2026-12-26 04:48:17',NULL,NULL);
INSERT INTO `ont_edge` VALUES (13,2,4,16,18,'{}','2026-12-26 04:48:18','HT-2026-018->P001',6);
INSERT INTO `ont_edge` VALUES (14,2,4,17,19,'{}','2026-12-26 04:48:18','HT-2026-021->P002',6);
INSERT INTO `ont_edge` VALUES (15,2,5,18,21,'{}','2026-12-26 04:48:18','P001->ZB-2026-007',7);
INSERT INTO `ont_edge` VALUES (16,2,5,19,22,'{}','2026-12-26 04:48:18','P002->ZB-2026-011',7);
INSERT INTO `ont_edge` VALUES (17,2,5,20,21,'{}','2026-12-26 04:48:18','P003->ZB-2026-007',7);
INSERT INTO `ont_edge` VALUES (18,2,6,16,21,'{}','2026-12-26 04:48:18','HT-2026-018->ZB-2026-007',8);
INSERT INTO `ont_edge` VALUES (19,2,6,17,22,'{}','2026-12-26 04:48:18','HT-2026-021->ZB-2026-011',8);
INSERT INTO `ont_edge` VALUES (20,2,7,16,23,'{}','2026-12-26 04:48:18','HT-2026-018->CL-001',9);
INSERT INTO `ont_edge` VALUES (21,2,7,16,24,'{}','2026-12-26 04:48:18','HT-2026-018->CL-002',9);
INSERT INTO `ont_edge` VALUES (22,2,7,17,25,'{}','2026-12-26 04:48:18','HT-2026-021->CL-003',9);
INSERT INTO `ont_edge` VALUES (23,2,8,23,28,'{}','2026-12-26 04:49:17','RULE:R-CONTRACT-001:CL-001->CL-001',NULL);
INSERT INTO `ont_edge` VALUES (24,2,10,28,26,'{}','2026-12-26 04:49:17','RULE:R-CONTRACT-001:CL-001->PO-001',NULL);
INSERT INTO `ont_edge` VALUES (25,2,8,24,29,'{}','2026-12-26 04:49:18','RULE:R-CONTRACT-002:CL-002->CL-002',NULL);
INSERT INTO `ont_edge` VALUES (26,2,10,29,26,'{}','2026-12-26 04:49:18','RULE:R-CONTRACT-002:CL-002->PO-001',NULL);
INSERT INTO `ont_edge` VALUES (27,2,8,25,30,'{}','2026-12-26 04:49:18','RULE:R-CONTRACT-003:CL-003->CL-003',NULL);
INSERT INTO `ont_edge` VALUES (28,2,10,30,26,'{}','2026-12-26 04:49:18','RULE:R-CONTRACT-003:CL-003->PO-001',NULL);
/*!40000 ALTER TABLE `ont_edge` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_instance`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_instance` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `domain_id` bigint NOT NULL,
  `object_type_id` bigint NOT NULL,
  `name` varchar(255) NOT NULL,
  `props_json` json DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `external_key` varchar(255) DEFAULT NULL COMMENT '外部业务主键（映射同步用）',
  `mapping_id` bigint DEFAULT NULL COMMENT '最近一次由哪个映射同步写入（手工为 NULL）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_inst_type_ext` (`object_type_id`,`external_key`),
  KEY `idx_inst_domain_type` (`domain_id`,`object_type_id`)
) ENGINE=InnoDB AUTO_INCREMENT=38 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体实例';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_instance`
--

LOCK TABLES `ont_instance` WRITE;
/*!40000 ALTER TABLE `ont_instance` DISABLE KEYS */;
INSERT INTO `ont_instance` VALUES (1,1,1,'发电部','{\"职责\": \"电力生产与设备运行\"}','2026-12-26 04:48:15','2026-12-26 04:48:15',NULL,NULL);
INSERT INTO `ont_instance` VALUES (2,1,1,'燃料管理部','{\"职责\": \"燃煤采购与库存管理\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (3,1,1,'财务部','{\"职责\": \"资金管理与预算管控\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (4,1,1,'安全监察部','{\"职责\": \"安全生产监督\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (5,1,2,'燃煤供应中断风险','{\"等级\": \"高\", \"类别\": \"运营风险\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (6,1,2,'安全生产风险','{\"等级\": \"高\", \"类别\": \"安全风险\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (7,1,2,'资金流动性风险','{\"等级\": \"中\", \"类别\": \"财务风险\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (8,1,2,'设备老化风险','{\"等级\": \"中\", \"类别\": \"运营风险\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (9,1,3,'备用煤源协议','{\"负责人\": \"燃料管理部\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (10,1,3,'安全培训计划','{\"负责人\": \"安全监察部\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (11,1,3,'资金预算管控','{\"负责人\": \"财务部\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (12,1,3,'设备检修计划','{\"负责人\": \"发电部\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (13,1,4,'全面风险管理办法','{\"文号\": \"DT-RM-001\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (14,1,4,'安全生产责任制','{\"文号\": \"DT-SF-002\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (15,1,4,'采购管理办法','{\"文号\": \"DT-PU-003\"}','2026-12-26 04:48:16','2026-12-26 04:48:16',NULL,NULL);
INSERT INTO `ont_instance` VALUES (16,2,5,'设备采购合同','{\"合同类型\": \"采购合同\", \"合同编号\": \"HT-2026-018\", \"合同金额\": \"860万元\", \"签订日期\": \"2026-03-12\"}','2026-12-26 04:48:18','2026-12-26 04:48:18','HT-2026-018',1);
INSERT INTO `ont_instance` VALUES (17,2,5,'厂区改造施工合同','{\"合同类型\": \"施工合同\", \"合同编号\": \"HT-2026-021\", \"合同金额\": \"1250万元\", \"签订日期\": \"2026-04-02\"}','2026-12-26 04:48:18','2026-12-26 04:48:18','HT-2026-021',1);
INSERT INTO `ont_instance` VALUES (18,2,6,'华信机电有限公司','{\"联系人\": \"刘强\", \"注册资本\": \"2000万元\", \"联系电话\": \"0512-66881234\", \"风险等级\": \"中\", \"统一社会信用代码\": \"91320000MA1X8K2P7Q\"}','2026-12-26 04:48:18','2026-12-26 04:48:18','P001',2);
INSERT INTO `ont_instance` VALUES (19,2,6,'恒远建设集团有限公司','{\"资质\": \"建筑工程施工总承包一级\", \"注册资本\": \"8000万元\", \"风险等级\": \"低\", \"统一社会信用代码\": \"91320000MA1W3T9L5N\"}','2026-12-26 04:48:18','2026-12-26 04:48:18','P002',2);
INSERT INTO `ont_instance` VALUES (20,2,6,'鑫达商贸有限公司','{\"联系人\": \"刘强\", \"注册资本\": \"500万元\", \"联系电话\": \"0512-66881234\", \"风险等级\": \"高\", \"统一社会信用代码\": \"91320000MA1Y6R4M2D\"}','2026-12-26 04:48:18','2026-12-26 04:48:18','P003',2);
INSERT INTO `ont_instance` VALUES (21,2,7,'2026年设备采购招标项目','{\"中标方\": \"华信机电有限公司\", \"招标方式\": \"公开招标\", \"招标编号\": \"ZB-2026-007\", \"预算金额\": \"900万元\"}','2026-12-26 04:48:18','2026-12-26 04:48:18','ZB-2026-007',3);
INSERT INTO `ont_instance` VALUES (22,2,7,'厂区改造工程招标项目','{\"中标方\": \"恒远建设集团有限公司\", \"招标方式\": \"公开招标\", \"招标编号\": \"ZB-2026-011\", \"预算金额\": \"1300万元\"}','2026-12-26 04:48:18','2026-12-26 04:48:18','ZB-2026-011',3);
INSERT INTO `ont_instance` VALUES (23,2,8,'预付款条款（设备采购合同）','{\"所属合同\": \"设备采购合同\", \"约定内容\": \"合同签订后3日内预付合同总额40%\", \"预付款比例(%)\": 40.0}','2026-12-26 04:48:18','2026-12-26 04:48:18','CL-001',4);
INSERT INTO `ont_instance` VALUES (24,2,8,'质保条款（设备采购合同）','{\"所属合同\": \"设备采购合同\", \"约定内容\": \"质保期1年，质保金5%\", \"质保期(月)\": 12}','2026-12-26 04:48:18','2026-12-26 04:48:18','CL-002',4);
INSERT INTO `ont_instance` VALUES (25,2,8,'违约金条款（厂区改造施工合同）','{\"所属合同\": \"厂区改造施工合同\", \"约定内容\": \"逾期竣工每日按合同总额0.1%支付违约金\", \"违约金日比例(%)\": 0.1}','2026-12-26 04:48:18','2026-12-26 04:48:18','CL-003',4);
INSERT INTO `ont_instance` VALUES (26,2,10,'合同管理办法','{\"文号\": \"HT-GL-001\"}','2026-12-26 04:48:18','2026-12-26 04:48:18','PO-001',5);
INSERT INTO `ont_instance` VALUES (27,2,10,'招标采购管理办法','{\"文号\": \"ZB-GL-002\"}','2026-12-26 04:48:18','2026-12-26 04:48:18','PO-002',5);
INSERT INTO `ont_instance` VALUES (28,2,9,'预付款比例过高','{\"阈值\": \"> 30\", \"实测值\": \"40\", \"严重程度\": \"高\", \"命中对象\": \"预付款条款（设备采购合同）\", \"异常描述\": \"预付款条款（设备采购合同）：预付款比例为 40%，超过制度规定的 30% 上限\", \"来源规则\": \"预付款比例过高（R-CONTRACT-001）\"}','2026-12-26 04:49:17','2026-12-26 04:49:17','RULE:R-CONTRACT-001:CL-001',NULL);
INSERT INTO `ont_instance` VALUES (29,2,9,'质保期不足','{\"阈值\": \"< 24\", \"实测值\": \"12\", \"严重程度\": \"中\", \"命中对象\": \"质保条款（设备采购合同）\", \"异常描述\": \"质保条款（设备采购合同）：质保期 12 个月，低于制度要求的 24 个月（2 年）\", \"来源规则\": \"质保期不足（R-CONTRACT-002）\"}','2026-12-26 04:49:17','2026-12-26 04:49:17','RULE:R-CONTRACT-002:CL-002',NULL);
INSERT INTO `ont_instance` VALUES (30,2,9,'违约金比例偏高','{\"阈值\": \"> 0.05\", \"实测值\": \"0.1\", \"严重程度\": \"中\", \"命中对象\": \"违约金条款（厂区改造施工合同）\", \"异常描述\": \"违约金条款（厂区改造施工合同）：逾期违约金每日 0.1%，超过制度规定的 0.05% 上限\", \"来源规则\": \"违约金比例偏高（R-CONTRACT-003）\"}','2026-12-26 04:49:18','2026-12-26 04:49:18','RULE:R-CONTRACT-003:CL-003',NULL);
/*!40000 ALTER TABLE `ont_instance` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_mapping`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_mapping` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `domain_id` bigint NOT NULL,
  `datasource_id` bigint NOT NULL,
  `name` varchar(128) NOT NULL COMMENT '映射名称',
  `kind` varchar(16) NOT NULL COMMENT 'INSTANCE / EDGE',
  `target_type_id` bigint NOT NULL COMMENT 'INSTANCE=对象类型id，EDGE=关系类型id',
  `query_sql` text NOT NULL COMMENT '只读 SELECT 查询',
  `key_col` varchar(128) DEFAULT NULL COMMENT 'INSTANCE：业务主键列（幂等键）',
  `name_col` varchar(128) DEFAULT NULL COMMENT 'INSTANCE：实例名称列',
  `src_key_col` varchar(128) DEFAULT NULL COMMENT 'EDGE：源实例业务主键列',
  `dst_key_col` varchar(128) DEFAULT NULL COMMENT 'EDGE：目标实例业务主键列',
  `props_cols` json DEFAULT NULL COMMENT '属性映射 {"属性名":"列名"}',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `cleanup_missing` tinyint NOT NULL DEFAULT '0' COMMENT '1=同步后清理源端已删除的同步记录（仅 external_key 非空）',
  `last_sync_at` datetime DEFAULT NULL,
  `last_sync_status` varchar(16) DEFAULT NULL COMMENT 'SUCCESS / FAILED',
  `last_sync_msg` varchar(512) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ont_map_domain_name` (`domain_id`,`name`),
  KEY `idx_ont_map_domain` (`domain_id`),
  KEY `idx_ont_map_ds` (`datasource_id`)
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体映射（外部数据 -> 实例/边）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_mapping`
--

LOCK TABLES `ont_mapping` WRITE;
/*!40000 ALTER TABLE `ont_mapping` DISABLE KEYS */;
INSERT INTO `ont_mapping` VALUES (1,2,1,'合同 → CONTRACT','INSTANCE',5,'SELECT contract_code, contract_name, contract_type, amount, sign_date FROM contract','contract_code','contract_name',NULL,NULL,'{\"合同类型\": \"contract_type\", \"合同编号\": \"contract_code\", \"合同金额\": \"amount\", \"签订日期\": \"sign_date\"}',1,0,'2026-12-26 04:48:18','SUCCESS','共 2 行：新增 2，更新 0，跳过 0',1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_mapping` VALUES (2,2,1,'相对方 → PARTY','INSTANCE',6,'SELECT party_code, party_name, credit_code, capital, qualification, contact, phone, risk_level FROM party','party_code','party_name',NULL,NULL,'{\"资质\": \"qualification\", \"联系人\": \"contact\", \"注册资本\": \"capital\", \"联系电话\": \"phone\", \"风险等级\": \"risk_level\", \"统一社会信用代码\": \"credit_code\"}',1,0,'2026-12-26 04:48:18','SUCCESS','共 3 行：新增 3，更新 0，跳过 0',1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_mapping` VALUES (3,2,1,'招标项目 → PROJECT','INSTANCE',7,'SELECT bid_no, project_name, budget, bid_method, winner FROM bid_project','bid_no','project_name',NULL,NULL,'{\"中标方\": \"winner\", \"招标方式\": \"bid_method\", \"招标编号\": \"bid_no\", \"预算金额\": \"budget\"}',1,0,'2026-12-26 04:48:18','SUCCESS','共 2 行：新增 2，更新 0，跳过 0',1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_mapping` VALUES (4,2,1,'条款 → CLAUSE','INSTANCE',8,'SELECT c.clause_code, c.clause_name, ct.contract_name, c.content, c.prepay_ratio, c.warranty_months, c.penalty_daily_rate FROM contract_clause c JOIN contract ct ON ct.contract_code = c.contract_code','clause_code','clause_name',NULL,NULL,'{\"所属合同\": \"contract_name\", \"约定内容\": \"content\", \"质保期(月)\": \"warranty_months\", \"预付款比例(%)\": \"prepay_ratio\", \"违约金日比例(%)\": \"penalty_daily_rate\"}',1,0,'2026-12-26 04:48:18','SUCCESS','共 3 行：新增 3，更新 0，跳过 0',1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_mapping` VALUES (5,2,1,'制度 → POLICY','INSTANCE',10,'SELECT policy_code, policy_name, doc_no FROM policy','policy_code','policy_name',NULL,NULL,'{\"文号\": \"doc_no\"}',1,0,'2026-12-26 04:48:18','SUCCESS','共 2 行：新增 2，更新 0，跳过 0',1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_mapping` VALUES (6,2,1,'签约方 → SIGNED_WITH','EDGE',4,'SELECT contract_code AS src_key, party_code AS dst_key FROM contract_party',NULL,NULL,'src_key','dst_key',NULL,1,0,'2026-12-26 04:48:18','SUCCESS','共 2 行：新增 2，更新 0，跳过 0',1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_mapping` VALUES (7,2,1,'参与投标 → BID_FOR','EDGE',5,'SELECT party_code AS src_key, project_bid_no AS dst_key FROM party_project',NULL,NULL,'src_key','dst_key',NULL,1,0,'2026-12-26 04:48:18','SUCCESS','共 3 行：新增 3，更新 0，跳过 0',1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_mapping` VALUES (8,2,1,'对应项目 → FROM_PROJECT','EDGE',6,'SELECT contract_code AS src_key, project_bid_no AS dst_key FROM contract_project',NULL,NULL,'src_key','dst_key',NULL,1,0,'2026-12-26 04:48:18','SUCCESS','共 2 行：新增 2，更新 0，跳过 0',1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_mapping` VALUES (9,2,1,'包含条款 → CONTAINS','EDGE',7,'SELECT contract_code AS src_key, clause_code AS dst_key FROM contract_clause',NULL,NULL,'src_key','dst_key',NULL,1,0,'2026-12-26 04:48:18','SUCCESS','共 3 行：新增 3，更新 0，跳过 0',1,'2026-12-26 04:48:18','2026-12-26 04:48:18');
/*!40000 ALTER TABLE `ont_mapping` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_object_type`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_object_type` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `domain_id` bigint NOT NULL,
  `version_id` bigint NOT NULL DEFAULT '0' COMMENT '所属版本 id；0 表示当前草稿',
  `code` varchar(64) NOT NULL COMMENT '类型编码',
  `name` varchar(128) NOT NULL COMMENT '类型名称',
  `color` varchar(32) NOT NULL DEFAULT '#4E7FFF' COMMENT '图节点颜色',
  `description` varchar(512) DEFAULT NULL,
  `properties_json` json DEFAULT NULL COMMENT '属性定义',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ot_domain_version_code` (`domain_id`,`version_id`,`code`),
  KEY `idx_ot_domain` (`domain_id`),
  KEY `idx_ot_version` (`version_id`)
) ENGINE=InnoDB AUTO_INCREMENT=30 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体对象类型';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_object_type`
--

LOCK TABLES `ont_object_type` WRITE;
/*!40000 ALTER TABLE `ont_object_type` DISABLE KEYS */;
INSERT INTO `ont_object_type` VALUES (1,1,0,'ORG','组织','#4E7FFF','公司内部部门/单位',NULL,'2026-12-26 04:48:15','2026-12-26 04:48:15');
INSERT INTO `ont_object_type` VALUES (2,1,0,'RISK','风险点','#F56C6C','可能影响目标达成的风险事件',NULL,'2026-12-26 04:48:15','2026-12-26 04:48:15');
INSERT INTO `ont_object_type` VALUES (3,1,0,'CONTROL','控制措施','#67C23A','应对风险的具体措施',NULL,'2026-12-26 04:48:15','2026-12-26 04:48:15');
INSERT INTO `ont_object_type` VALUES (4,1,0,'RULE','制度','#E6A23C','措施依据的管理制度',NULL,'2026-12-26 04:48:15','2026-12-26 04:48:15');
INSERT INTO `ont_object_type` VALUES (5,2,0,'CONTRACT','合同','#4E7FFF','公司对外签订的各类合同',NULL,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_object_type` VALUES (6,2,0,'PARTY','相对方','#67C23A','合同相对方、投标人等外部主体',NULL,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_object_type` VALUES (7,2,0,'PROJECT','招标项目','#E6A23C','采购 / 工程招标项目',NULL,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_object_type` VALUES (8,2,0,'CLAUSE','条款','#909399','合同中的关键条款',NULL,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_object_type` VALUES (9,2,0,'ANOMALY','异常','#F56C6C','合同审查发现的异常或风险点',NULL,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_object_type` VALUES (10,2,0,'POLICY','制度','#A855F7','审查依据的管理制度',NULL,'2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_object_type` VALUES (11,3,0,'PURCHASE_CONTRACT','采购合同','#4E7FFF','采购方与供应商签订的协议，约定交易金额、交付要求和付款条件。','[{\"code\": \"contract_no\", \"name\": \"合同编号\", \"unit\": \"\", \"source\": \"NATIVE\", \"dataType\": \"TEXT\", \"identity\": true, \"required\": true, \"description\": \"在采购域内识别一份合同的业务编号。\"}, {\"code\": \"amount\", \"name\": \"合同金额\", \"unit\": \"元\", \"source\": \"NATIVE\", \"dataType\": \"DECIMAL\", \"identity\": false, \"required\": true, \"description\": \"合同约定的含税总金额，按人民币元记录。\"}, {\"code\": \"signed_on\", \"name\": \"签订日期\", \"unit\": \"\", \"source\": \"NATIVE\", \"dataType\": \"DATE\", \"identity\": false, \"required\": false, \"description\": \"合同双方完成签署的日期。\"}]','2026-12-26 04:57:10','2026-12-26 05:01:32');
INSERT INTO `ont_object_type` VALUES (12,3,0,'PURCHASE_ORDER','采购订单','#06B6D4','依据采购合同下达的订货单据，记录本次订购的商品、数量和金额。','[]','2026-12-26 04:57:45','2026-12-26 04:57:45');
INSERT INTO `ont_object_type` VALUES (28,3,5,'PURCHASE_CONTRACT','采购合同','#4E7FFF','采购方与供应商签订的协议，约定交易金额、交付要求和付款条件。','[{\"code\": \"contract_no\", \"name\": \"合同编号\", \"unit\": \"\", \"source\": \"NATIVE\", \"dataType\": \"TEXT\", \"identity\": true, \"required\": true, \"description\": \"在采购域内识别一份合同的业务编号。\"}, {\"code\": \"amount\", \"name\": \"合同金额\", \"unit\": \"元\", \"source\": \"NATIVE\", \"dataType\": \"DECIMAL\", \"identity\": false, \"required\": true, \"description\": \"合同约定的含税总金额，按人民币元记录。\"}, {\"code\": \"signed_on\", \"name\": \"签订日期\", \"unit\": \"\", \"source\": \"NATIVE\", \"dataType\": \"DATE\", \"identity\": false, \"required\": false, \"description\": \"合同双方完成签署的日期。\"}]','2026-12-26 05:04:55','2026-12-26 05:04:55');
INSERT INTO `ont_object_type` VALUES (29,3,5,'PURCHASE_ORDER','采购订单','#06B6D4','依据采购合同下达的订货单据，记录本次订购的商品、数量和金额。','[]','2026-12-26 05:04:55','2026-12-26 05:04:55');
/*!40000 ALTER TABLE `ont_object_type` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_relation_type`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_relation_type` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `domain_id` bigint NOT NULL,
  `version_id` bigint NOT NULL DEFAULT '0' COMMENT '所属版本 id；0 表示当前草稿',
  `code` varchar(64) NOT NULL COMMENT '关系编码',
  `name` varchar(128) NOT NULL COMMENT '关系名称',
  `src_type_id` bigint NOT NULL COMMENT '源对象类型',
  `dst_type_id` bigint NOT NULL COMMENT '目标对象类型',
  `description` varchar(512) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rt_domain_version_code` (`domain_id`,`version_id`,`code`),
  KEY `idx_rt_domain` (`domain_id`),
  KEY `idx_rt_version` (`version_id`)
) ENGINE=InnoDB AUTO_INCREMENT=19 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体关系类型';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_relation_type`
--

LOCK TABLES `ont_relation_type` WRITE;
/*!40000 ALTER TABLE `ont_relation_type` DISABLE KEYS */;
INSERT INTO `ont_relation_type` VALUES (1,1,0,'OWNS_RISK','拥有风险',1,2,'组织负责管理该风险','2026-12-26 04:48:15','2026-12-26 04:48:15');
INSERT INTO `ont_relation_type` VALUES (2,1,0,'MITIGATED_BY','应对措施',2,3,'风险由该措施进行缓释','2026-12-26 04:48:15','2026-12-26 04:48:15');
INSERT INTO `ont_relation_type` VALUES (3,1,0,'BASED_ON','依据制度',3,4,'措施执行所依据的制度','2026-12-26 04:48:15','2026-12-26 04:48:15');
INSERT INTO `ont_relation_type` VALUES (4,2,0,'SIGNED_WITH','签约方',5,6,'合同的签约相对方','2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_relation_type` VALUES (5,2,0,'BID_FOR','参与投标',6,7,'相对方参与该招标项目','2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_relation_type` VALUES (6,2,0,'FROM_PROJECT','对应项目',5,7,'合同对应的招标项目','2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_relation_type` VALUES (7,2,0,'CONTAINS','包含条款',5,8,'合同包含的条款','2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_relation_type` VALUES (8,2,0,'HIT_ANOMALY','命中异常',8,9,'条款审查发现的异常','2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_relation_type` VALUES (9,2,0,'PARTY_HIT_ANOMALY','关联异常',6,9,'相对方关联的审查异常','2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_relation_type` VALUES (10,2,0,'VIOLATES','违反制度',9,10,'异常违反的制度依据','2026-12-26 04:48:18','2026-12-26 04:48:18');
INSERT INTO `ont_relation_type` VALUES (11,3,0,'HAS_ORDER','关联订单',11,12,'采购合同约定的采购内容，通过与合同关联的采购订单落实。','2026-12-26 04:58:00','2026-12-26 04:58:00');
INSERT INTO `ont_relation_type` VALUES (18,3,5,'HAS_ORDER','关联订单',28,29,'采购合同约定的采购内容，通过与合同关联的采购订单落实。','2026-12-26 05:04:55','2026-12-26 05:04:55');
/*!40000 ALTER TABLE `ont_relation_type` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_sync_log`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_sync_log` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `mapping_id` bigint NOT NULL,
  `domain_id` bigint NOT NULL,
  `status` varchar(16) NOT NULL COMMENT 'SUCCESS / FAILED',
  `total_rows` int NOT NULL DEFAULT '0',
  `created_cnt` int NOT NULL DEFAULT '0',
  `updated_cnt` int NOT NULL DEFAULT '0',
  `skipped_cnt` int NOT NULL DEFAULT '0',
  `deleted_cnt` int NOT NULL DEFAULT '0' COMMENT '清理条数',
  `error_msg` varchar(1024) DEFAULT NULL,
  `duration_ms` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_sync_log_mapping` (`mapping_id`,`id`)
) ENGINE=InnoDB AUTO_INCREMENT=14 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体同步日志';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_sync_log`
--

LOCK TABLES `ont_sync_log` WRITE;
/*!40000 ALTER TABLE `ont_sync_log` DISABLE KEYS */;
INSERT INTO `ont_sync_log` VALUES (1,1,2,'SUCCESS',2,2,0,0,0,'共 2 行：新增 2，更新 0，跳过 0',24,'2026-12-26 04:48:18');
INSERT INTO `ont_sync_log` VALUES (2,2,2,'SUCCESS',3,3,0,0,0,'共 3 行：新增 3，更新 0，跳过 0',25,'2026-12-26 04:48:18');
INSERT INTO `ont_sync_log` VALUES (3,3,2,'SUCCESS',2,2,0,0,0,'共 2 行：新增 2，更新 0，跳过 0',43,'2026-12-26 04:48:18');
INSERT INTO `ont_sync_log` VALUES (4,4,2,'SUCCESS',3,3,0,0,0,'共 3 行：新增 3，更新 0，跳过 0',28,'2026-12-26 04:48:18');
INSERT INTO `ont_sync_log` VALUES (5,5,2,'SUCCESS',2,2,0,0,0,'共 2 行：新增 2，更新 0，跳过 0',18,'2026-12-26 04:48:18');
INSERT INTO `ont_sync_log` VALUES (6,6,2,'SUCCESS',2,2,0,0,0,'共 2 行：新增 2，更新 0，跳过 0',21,'2026-12-26 04:48:18');
INSERT INTO `ont_sync_log` VALUES (7,7,2,'SUCCESS',3,3,0,0,0,'共 3 行：新增 3，更新 0，跳过 0',31,'2026-12-26 04:48:18');
INSERT INTO `ont_sync_log` VALUES (8,8,2,'SUCCESS',2,2,0,0,0,'共 2 行：新增 2，更新 0，跳过 0',18,'2026-12-26 04:48:18');
INSERT INTO `ont_sync_log` VALUES (9,9,2,'SUCCESS',3,3,0,0,0,'共 3 行：新增 3，更新 0，跳过 0',27,'2026-12-26 04:48:18');
/*!40000 ALTER TABLE `ont_sync_log` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ont_version`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ont_version` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `domain_id` bigint NOT NULL,
  `version_no` int NOT NULL,
  `version_label` varchar(64) DEFAULT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'DRAFT',
  `snapshot_json` mediumtext,
  `sha256` varchar(64) DEFAULT NULL,
  `type_count` int NOT NULL DEFAULT '0',
  `relation_count` int NOT NULL DEFAULT '0',
  `change_note` varchar(512) DEFAULT NULL,
  `published_by` bigint DEFAULT NULL,
  `published_at` datetime DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ont_version_domain_no` (`domain_id`,`version_no`),
  KEY `idx_ont_version_domain` (`domain_id`),
  KEY `idx_ont_version_status` (`domain_id`,`status`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体版本';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ont_version`
--

LOCK TABLES `ont_version` WRITE;
/*!40000 ALTER TABLE `ont_version` DISABLE KEYS */;
INSERT INTO `ont_version` VALUES (5,3,1,'采购建模示例','PUBLISHED','{\"types\":[{\"code\":\"PURCHASE_CONTRACT\",\"name\":\"采购合同\",\"color\":\"#4E7FFF\",\"description\":\"采购方与供应商签订的协议，约定交易金额、交付要求和付款条件。\",\"properties\":[{\"code\":\"contract_no\",\"name\":\"合同编号\",\"description\":\"在采购域内识别一份合同的业务编号。\",\"dataType\":\"TEXT\",\"unit\":\"\",\"required\":true,\"source\":\"NATIVE\",\"identity\":true},{\"code\":\"amount\",\"name\":\"合同金额\",\"description\":\"合同约定的含税总金额，按人民币元记录。\",\"dataType\":\"DECIMAL\",\"unit\":\"元\",\"required\":true,\"source\":\"NATIVE\",\"identity\":false},{\"code\":\"signed_on\",\"name\":\"签订日期\",\"description\":\"合同双方完成签署的日期。\",\"dataType\":\"DATE\",\"unit\":\"\",\"required\":false,\"source\":\"NATIVE\",\"identity\":false}]},{\"code\":\"PURCHASE_ORDER\",\"name\":\"采购订单\",\"color\":\"#06B6D4\",\"description\":\"依据采购合同下达的订货单据，记录本次订购的商品、数量和金额。\"}],\"relations\":[{\"code\":\"HAS_ORDER\",\"name\":\"关联订单\",\"srcCode\":\"PURCHASE_CONTRACT\",\"dstCode\":\"PURCHASE_ORDER\",\"description\":\"采购合同约定的采购内容，通过与合同关联的采购订单落实。\"}]}','982775173a0ce57e8127186f2658cb8442f614a7c0307e12a7be3a2cd33690b1',2,1,'隔离环境下的对象、属性和关系定义示例，供对照草稿使用。',1,'2026-12-26 13:04:55',1,'2026-12-26 05:04:55','2026-12-26 05:04:55');
/*!40000 ALTER TABLE `ont_version` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `review_rule`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `review_rule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `domain_id` bigint NOT NULL COMMENT '所属本体域',
  `code` varchar(64) NOT NULL COMMENT '规则编码（域内唯一；生成异常/边的 external_key 前缀 RULE:{code}:）',
  `name` varchar(128) NOT NULL COMMENT '规则名称',
  `object_type_id` bigint NOT NULL COMMENT '检测对象类型 id（如条款 CLAUSE）',
  `field_key` varchar(128) NOT NULL COMMENT '参与比较的属性名（实例 props_json 的 key，如 预付款比例(%)）',
  `value_type` varchar(16) NOT NULL DEFAULT 'NUMERIC' COMMENT '比较类型：NUMERIC 数值 / TEXT 文本 / CROSS_FIELD 同实例跨字段',
  `operator` varchar(16) NOT NULL COMMENT '比较符：GT / GTE / LT / LTE / EQ / BETWEEN',
  `threshold` decimal(18,4) NOT NULL COMMENT '阈值',
  `threshold2` decimal(18,4) DEFAULT NULL COMMENT 'BETWEEN 上限',
  `text_value` varchar(512) DEFAULT NULL COMMENT '文本比较目标值（TEXT 用）',
  `compare_field` varchar(128) DEFAULT NULL COMMENT '跨字段比较的另一属性名（CROSS_FIELD 用）',
  `fix_field` varchar(128) DEFAULT NULL COMMENT '修复写入的属性名，默认等于 field_key',
  `fix_value` varchar(512) DEFAULT NULL COMMENT '文本规则的合规值（TEXT 用，跨字段规则可覆盖边界值）',
  `severity` varchar(16) NOT NULL DEFAULT '中' COMMENT '严重程度：高/中/低',
  `anomaly_name` varchar(128) DEFAULT NULL COMMENT '异常实例名称模板（留空用规则名称；支持 {name} {field} {value} {threshold} {threshold2}）',
  `anomaly_desc` varchar(512) DEFAULT NULL COMMENT '异常描述模板（同上占位符）',
  `policy_code` varchar(64) DEFAULT NULL COMMENT '依据制度（POLICY 实例 external_key），可空',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `last_run_at` datetime DEFAULT NULL COMMENT '最近一次检测时间',
  `last_hit_count` int DEFAULT NULL COMMENT '最近一次命中数',
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_review_rule_domain_code` (`domain_id`,`code`),
  KEY `idx_review_rule_domain` (`domain_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='本体审查指标规则（阈值 -> 自动生成异常实例）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `review_rule`
--

LOCK TABLES `review_rule` WRITE;
/*!40000 ALTER TABLE `review_rule` DISABLE KEYS */;
INSERT INTO `review_rule` VALUES (1,2,'R-CONTRACT-001','预付款比例过高',8,'预付款比例(%)','NUMERIC','GT',30.0000,NULL,NULL,NULL,NULL,NULL,'高','预付款比例过高','{name}：预付款比例为 {value}%，超过制度规定的 {threshold}% 上限','PO-001',1,'2026-12-28 07:04:35',1,1,'2026-12-26 04:49:17','2026-12-28 07:04:35');
INSERT INTO `review_rule` VALUES (2,2,'R-CONTRACT-002','质保期不足',8,'质保期(月)','NUMERIC','LT',24.0000,NULL,NULL,NULL,NULL,NULL,'中','质保期不足','{name}：质保期 {value} 个月，低于制度要求的 {threshold} 个月（2 年）','PO-001',1,'2026-12-28 07:04:35',1,1,'2026-12-26 04:49:17','2026-12-28 07:04:35');
INSERT INTO `review_rule` VALUES (3,2,'R-CONTRACT-003','违约金比例偏高',8,'违约金日比例(%)','NUMERIC','GT',0.0500,NULL,NULL,NULL,NULL,NULL,'中','违约金比例偏高','{name}：逾期违约金每日 {value}%，超过制度规定的 {threshold}% 上限','PO-001',1,'2026-12-28 07:04:35',1,1,'2026-12-26 04:49:17','2026-12-28 07:04:35');
/*!40000 ALTER TABLE `review_rule` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `sys_org`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_org` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `parent_id` bigint NOT NULL DEFAULT '0' COMMENT '父组织ID，0=根',
  `code` varchar(64) NOT NULL COMMENT '组织编码',
  `name` varchar(128) NOT NULL COMMENT '组织名称',
  `sort` int NOT NULL DEFAULT '0' COMMENT '同级排序',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_org_code` (`code`),
  KEY `idx_org_parent` (`parent_id`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='组织/部门';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `sys_org`
--

LOCK TABLES `sys_org` WRITE;
/*!40000 ALTER TABLE `sys_org` DISABLE KEYS */;
INSERT INTO `sys_org` VALUES (1,0,'HQ','集团总部',0,1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `sys_org` VALUES (2,1,'POWER','发电部',1,1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `sys_org` VALUES (3,1,'FUEL','燃料管理部',2,1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `sys_org` VALUES (4,1,'FINANCE','财务部',3,1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `sys_org` VALUES (5,1,'SAFETY','安全监察部',4,1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
/*!40000 ALTER TABLE `sys_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `sys_permission`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_permission` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(64) NOT NULL COMMENT '权限编码，如 ontology:edit',
  `name` varchar(128) NOT NULL,
  `module` varchar(32) NOT NULL COMMENT '所属模块：概览/本体/知识库/智能体/工具/系统',
  `type` varchar(16) NOT NULL DEFAULT 'MENU' COMMENT 'MENU 菜单 / BUTTON 按钮',
  `sort` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_perm_code` (`code`)
) ENGINE=InnoDB AUTO_INCREMENT=24 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='权限点';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `sys_permission`
--

LOCK TABLES `sys_permission` WRITE;
/*!40000 ALTER TABLE `sys_permission` DISABLE KEYS */;
INSERT INTO `sys_permission` VALUES (1,'knowledge:edit','知识库编辑','知识库','BUTTON',21);
INSERT INTO `sys_permission` VALUES (2,'system:ai','模型配置','系统','MENU',53);
INSERT INTO `sys_permission` VALUES (3,'agent:edit','智能体编辑','智能体','BUTTON',31);
INSERT INTO `sys_permission` VALUES (4,'tool:edit','工具编辑','工具','BUTTON',32);
INSERT INTO `sys_permission` VALUES (5,'workflow:view','工作流','工作流','MENU',45);
INSERT INTO `sys_permission` VALUES (6,'workflow:edit','工作流编辑','工作流','BUTTON',46);
INSERT INTO `sys_permission` VALUES (7,'overview:view','概览查看','概览','MENU',1);
INSERT INTO `sys_permission` VALUES (8,'ontology:view','本体查看','本体','MENU',10);
INSERT INTO `sys_permission` VALUES (9,'ontology:edit','本体编辑','本体','BUTTON',11);
INSERT INTO `sys_permission` VALUES (10,'knowledge:view','知识库','知识库','MENU',20);
INSERT INTO `sys_permission` VALUES (11,'agent:view','智能体','智能体','MENU',30);
INSERT INTO `sys_permission` VALUES (12,'tool:view','工具','工具','MENU',40);
INSERT INTO `sys_permission` VALUES (13,'system:org','组织管理','系统','MENU',50);
INSERT INTO `sys_permission` VALUES (14,'system:user','用户管理','系统','MENU',51);
INSERT INTO `sys_permission` VALUES (15,'system:role','角色权限','系统','MENU',52);
INSERT INTO `sys_permission` VALUES (16,'tool:mcp','MCP 服务管理','工具','BUTTON',33);
INSERT INTO `sys_permission` VALUES (17,'workflow:approve','工作流审批','工作流','BUTTON',47);
INSERT INTO `sys_permission` VALUES (18,'observe:view','运行追踪','运行追踪','MENU',48);
INSERT INTO `sys_permission` VALUES (19,'eval:view','效果评测','效果评测','MENU',49);
INSERT INTO `sys_permission` VALUES (20,'eval:edit','评测编辑','效果评测','BUTTON',50);
INSERT INTO `sys_permission` VALUES (21,'ontology:approve','本体变更审批','本体','BUTTON',12);
INSERT INTO `sys_permission` VALUES (22,'prompt:view','提示词','提示词','MENU',60);
INSERT INTO `sys_permission` VALUES (23,'prompt:edit','提示词编辑','提示词','BUTTON',61);
/*!40000 ALTER TABLE `sys_permission` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `sys_role`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_role` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(64) NOT NULL COMMENT '角色编码',
  `name` varchar(128) NOT NULL COMMENT '角色名称',
  `description` varchar(512) DEFAULT NULL,
  `data_scope` varchar(20) NOT NULL DEFAULT 'ORG_AND_CHILD' COMMENT '数据范围',
  `status` tinyint NOT NULL DEFAULT '1',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_code` (`code`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `sys_role`
--

LOCK TABLES `sys_role` WRITE;
/*!40000 ALTER TABLE `sys_role` DISABLE KEYS */;
INSERT INTO `sys_role` VALUES (1,'ADMIN','超级管理员','拥有全部权限，可管理组织、用户、角色','ALL',1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `sys_role` VALUES (2,'MODELER','本体建模师','可查看并维护本体，使用知识库与智能体','ORG_AND_CHILD',1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `sys_role` VALUES (3,'VIEWER','只读访客','只读查看，不能修改任何数据','ORG',1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `sys_role` VALUES (4,'ORG_ADMIN','组织管理员','管理本组织及下级的用户，可维护本体','ORG_AND_CHILD',1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
/*!40000 ALTER TABLE `sys_role` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `sys_role_permission`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_role_permission` (
  `role_id` bigint NOT NULL,
  `permission_id` bigint NOT NULL,
  PRIMARY KEY (`role_id`,`permission_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色权限关联';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `sys_role_permission`
--

LOCK TABLES `sys_role_permission` WRITE;
/*!40000 ALTER TABLE `sys_role_permission` DISABLE KEYS */;
INSERT INTO `sys_role_permission` VALUES (1,4);
INSERT INTO `sys_role_permission` VALUES (1,5);
INSERT INTO `sys_role_permission` VALUES (1,6);
INSERT INTO `sys_role_permission` VALUES (1,7);
INSERT INTO `sys_role_permission` VALUES (1,8);
INSERT INTO `sys_role_permission` VALUES (1,9);
INSERT INTO `sys_role_permission` VALUES (1,10);
INSERT INTO `sys_role_permission` VALUES (1,11);
INSERT INTO `sys_role_permission` VALUES (1,12);
INSERT INTO `sys_role_permission` VALUES (1,13);
INSERT INTO `sys_role_permission` VALUES (1,14);
INSERT INTO `sys_role_permission` VALUES (1,15);
INSERT INTO `sys_role_permission` VALUES (1,16);
INSERT INTO `sys_role_permission` VALUES (1,17);
INSERT INTO `sys_role_permission` VALUES (1,18);
INSERT INTO `sys_role_permission` VALUES (1,19);
INSERT INTO `sys_role_permission` VALUES (1,20);
INSERT INTO `sys_role_permission` VALUES (1,21);
INSERT INTO `sys_role_permission` VALUES (1,22);
INSERT INTO `sys_role_permission` VALUES (1,23);
INSERT INTO `sys_role_permission` VALUES (2,4);
INSERT INTO `sys_role_permission` VALUES (2,5);
INSERT INTO `sys_role_permission` VALUES (2,6);
INSERT INTO `sys_role_permission` VALUES (2,7);
INSERT INTO `sys_role_permission` VALUES (2,8);
INSERT INTO `sys_role_permission` VALUES (2,9);
INSERT INTO `sys_role_permission` VALUES (2,10);
INSERT INTO `sys_role_permission` VALUES (2,11);
INSERT INTO `sys_role_permission` VALUES (2,12);
INSERT INTO `sys_role_permission` VALUES (2,16);
INSERT INTO `sys_role_permission` VALUES (2,17);
INSERT INTO `sys_role_permission` VALUES (2,18);
INSERT INTO `sys_role_permission` VALUES (2,19);
INSERT INTO `sys_role_permission` VALUES (2,20);
INSERT INTO `sys_role_permission` VALUES (2,21);
INSERT INTO `sys_role_permission` VALUES (2,22);
INSERT INTO `sys_role_permission` VALUES (2,23);
INSERT INTO `sys_role_permission` VALUES (3,7);
INSERT INTO `sys_role_permission` VALUES (3,8);
INSERT INTO `sys_role_permission` VALUES (3,10);
INSERT INTO `sys_role_permission` VALUES (3,11);
INSERT INTO `sys_role_permission` VALUES (4,4);
INSERT INTO `sys_role_permission` VALUES (4,5);
INSERT INTO `sys_role_permission` VALUES (4,6);
INSERT INTO `sys_role_permission` VALUES (4,7);
INSERT INTO `sys_role_permission` VALUES (4,8);
INSERT INTO `sys_role_permission` VALUES (4,9);
INSERT INTO `sys_role_permission` VALUES (4,10);
INSERT INTO `sys_role_permission` VALUES (4,11);
INSERT INTO `sys_role_permission` VALUES (4,12);
INSERT INTO `sys_role_permission` VALUES (4,14);
INSERT INTO `sys_role_permission` VALUES (4,16);
INSERT INTO `sys_role_permission` VALUES (4,17);
INSERT INTO `sys_role_permission` VALUES (4,18);
INSERT INTO `sys_role_permission` VALUES (4,19);
INSERT INTO `sys_role_permission` VALUES (4,20);
INSERT INTO `sys_role_permission` VALUES (4,21);
INSERT INTO `sys_role_permission` VALUES (4,22);
INSERT INTO `sys_role_permission` VALUES (4,23);
/*!40000 ALTER TABLE `sys_role_permission` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `sys_user`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_user` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `username` varchar(64) NOT NULL COMMENT '登录名',
  `password` varchar(100) NOT NULL COMMENT 'BCrypt 密码哈希',
  `real_name` varchar(64) NOT NULL COMMENT '姓名',
  `org_id` bigint DEFAULT NULL COMMENT '所属组织',
  `phone` varchar(32) DEFAULT NULL,
  `email` varchar(128) DEFAULT NULL,
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `remark` varchar(255) DEFAULT NULL,
  `last_login_at` datetime DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_username` (`username`),
  KEY `idx_user_org` (`org_id`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `sys_user`
--

LOCK TABLES `sys_user` WRITE;
/*!40000 ALTER TABLE `sys_user` DISABLE KEYS */;
INSERT INTO `sys_user` VALUES (1,'admin','@NEW_DEMO_ACCOUNT@','系统管理员',1,NULL,NULL,1,NULL,'2026-12-28 15:05:10','2026-12-26 04:48:17','2026-12-28 07:05:10');
INSERT INTO `sys_user` VALUES (2,'wangxin','@NEW_DEMO_ACCOUNT@','王鑫',2,NULL,NULL,1,NULL,'2026-12-26 13:04:55','2026-12-26 04:48:17','2026-12-26 05:04:55');
INSERT INTO `sys_user` VALUES (3,'zhangwei','@NEW_DEMO_ACCOUNT@','张伟',3,NULL,NULL,1,NULL,NULL,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `sys_user` VALUES (4,'lina','@NEW_DEMO_ACCOUNT@','李娜',4,NULL,NULL,1,NULL,'2026-12-27 00:59:07','2026-12-26 04:48:17','2026-12-26 16:59:06');
INSERT INTO `sys_user` VALUES (5,'chenli','@NEW_DEMO_ACCOUNT@','陈立',2,NULL,NULL,1,NULL,NULL,'2026-12-26 04:48:17','2026-12-26 04:48:17');
/*!40000 ALTER TABLE `sys_user` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `sys_user_role`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_user_role` (
  `user_id` bigint NOT NULL,
  `role_id` bigint NOT NULL,
  PRIMARY KEY (`user_id`,`role_id`),
  KEY `idx_ur_role` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户角色关联';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `sys_user_role`
--

LOCK TABLES `sys_user_role` WRITE;
/*!40000 ALTER TABLE `sys_user_role` DISABLE KEYS */;
INSERT INTO `sys_user_role` VALUES (1,1);
INSERT INTO `sys_user_role` VALUES (2,2);
INSERT INTO `sys_user_role` VALUES (3,2);
INSERT INTO `sys_user_role` VALUES (4,3);
INSERT INTO `sys_user_role` VALUES (5,4);
/*!40000 ALTER TABLE `sys_user_role` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `tool_call_log`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tool_call_log` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tool_id` bigint NOT NULL COMMENT '工具 id',
  `tool_code` varchar(64) NOT NULL COMMENT '工具编码快照',
  `tool_name` varchar(64) NOT NULL COMMENT '工具名称快照',
  `agent_id` bigint DEFAULT NULL COMMENT '来源智能体；NULL 表示页面测试调用',
  `conversation_id` bigint DEFAULT NULL COMMENT '来源会话',
  `trigger_source` varchar(10) NOT NULL DEFAULT 'AUTO' COMMENT '触发来源：AUTO 自动 / MANUAL 人工引用 / TEST 页面测试',
  `user_id` bigint DEFAULT NULL COMMENT '调用人 user_id',
  `args_json` text COMMENT '调用入参 JSON',
  `result_text` mediumtext COMMENT '调用结果文本（已截断）',
  `status` varchar(16) NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS / ERROR',
  `error_msg` varchar(500) DEFAULT NULL COMMENT '失败原因',
  `duration_ms` int DEFAULT NULL COMMENT '耗时（毫秒）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_tcl_tool` (`tool_id`),
  KEY `idx_tcl_agent` (`agent_id`),
  KEY `idx_tcl_conv` (`conversation_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工具调用日志';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `tool_call_log`
--

LOCK TABLES `tool_call_log` WRITE;
/*!40000 ALTER TABLE `tool_call_log` DISABLE KEYS */;
/*!40000 ALTER TABLE `tool_call_log` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `tool_def`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tool_def` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `org_id` bigint NOT NULL DEFAULT '0' COMMENT '所属组织（数据范围过滤用）',
  `code` varchar(64) NOT NULL COMMENT '工具编码（模型 function name，全局唯一，字母开头仅字母数字下划线）',
  `name` varchar(64) NOT NULL COMMENT '工具名称（页面展示）',
  `description` varchar(500) NOT NULL COMMENT '工具说明（模型据此判断何时调用）',
  `type` varchar(16) NOT NULL DEFAULT 'HTTP' COMMENT 'BUILTIN 内置 / HTTP 接口',
  `config_json` text COMMENT 'HTTP 配置 JSON：{url, method, headers:[{name,value}]}',
  `params_json` text COMMENT '参数定义 JSON 数组：[{name,type,description,required}]',
  `server_id` bigint DEFAULT NULL COMMENT 'MCP 工具所属 MCP 服务 id',
  `remote_name` varchar(128) DEFAULT NULL COMMENT 'MCP 服务端工具原始名称',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `created_by` bigint DEFAULT NULL COMMENT '创建人 user_id',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tool_code` (`code`),
  KEY `idx_tool_org` (`org_id`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工具定义';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `tool_def`
--

LOCK TABLES `tool_def` WRITE;
/*!40000 ALTER TABLE `tool_def` DISABLE KEYS */;
INSERT INTO `tool_def` VALUES (1,0,'kb_search','知识库检索','按关键词检索知识库资料片段，返回命中的文档名、章节与原文内容。需要查找制度条款、管理办法等原始资料时调用。','BUILTIN',NULL,'[{\"name\":\"query\",\"type\":\"string\",\"description\":\"检索关键词或问题\",\"required\":true},{\"name\":\"topK\",\"type\":\"integer\",\"description\":\"返回片段数量（1~8，默认 4）\",\"required\":false}]',NULL,NULL,1,1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `tool_def` VALUES (2,0,'ont_search','本体数据检索','在本体域中按关键词检索实体（如合同、项目、风险点、组织）及其关系，返回实体属性和关系列表。需要查询结构化业务数据、实体关系时调用。','BUILTIN',NULL,'[{\"name\":\"keyword\",\"type\":\"string\",\"description\":\"要查找的实体名称或属性关键词\",\"required\":true},{\"name\":\"domainId\",\"type\":\"integer\",\"description\":\"本体域 id；不传则使用智能体绑定的本体域\",\"required\":false},{\"name\":\"domainIds\",\"type\":\"array\",\"description\":\"本体域 id 列表（多域检索）；不传则使用智能体绑定的所有本体域\",\"required\":false},{\"name\":\"limit\",\"type\":\"integer\",\"description\":\"返回实体数量（1~20，默认 8）\",\"required\":false}]',NULL,NULL,1,1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
INSERT INTO `tool_def` VALUES (3,1,'contract_review_agent','合同审查助手','调用「合同审查助手」智能体对合同条款、相对方与招投标、价款支付、质保与违约责任等进行合规审查，返回审查结论与制度依据。','AGENT','{\"agentId\":2}','[{\"name\":\"question\",\"type\":\"string\",\"description\":\"向该智能体提出的问题\",\"required\":true}]',NULL,NULL,1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
INSERT INTO `tool_def` VALUES (4,1,'risk_qa_agent','风险管理助手','调用「风险管理助手」智能体回答全面风险管理相关问题，结合风险制度知识库与风险本体数据给出结论。','AGENT','{\"agentId\":1}','[{\"name\":\"question\",\"type\":\"string\",\"description\":\"向该智能体提出的问题\",\"required\":true}]',NULL,NULL,1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
INSERT INTO `tool_def` VALUES (5,1,'platform_health','平台健康检查','调用平台健康检查接口，返回 MySQL、Neo4j、Redis 等依赖组件的连通状态，用于快速确认平台运行是否正常。','HTTP','{\"url\":\"http://127.0.0.1:8080/api/system/health\",\"method\":\"GET\",\"headers\":[]}','[]',NULL,NULL,1,1,'2026-12-28 07:04:35','2026-12-28 07:04:35');
/*!40000 ALTER TABLE `tool_def` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `trace_run`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `trace_run` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `trace_id` varchar(48) NOT NULL,
  `scene` varchar(24) NOT NULL,
  `ref_id` bigint DEFAULT NULL,
  `ref_name` varchar(128) DEFAULT NULL,
  `question` text,
  `answer_preview` text,
  `status` varchar(16) NOT NULL DEFAULT 'OK',
  `error_msg` varchar(1000) DEFAULT NULL,
  `duration_ms` int NOT NULL DEFAULT '0',
  `prompt_tokens` int NOT NULL DEFAULT '0',
  `completion_tokens` int NOT NULL DEFAULT '0',
  `span_count` int NOT NULL DEFAULT '0',
  `user_id` bigint DEFAULT NULL,
  `username` varchar(64) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_trace_run_id` (`trace_id`),
  KEY `idx_trace_scene_time` (`scene`,`created_at`),
  KEY `idx_trace_user` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运行追踪：一次请求一条';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `trace_run`
--

LOCK TABLES `trace_run` WRITE;
/*!40000 ALTER TABLE `trace_run` DISABLE KEYS */;
INSERT INTO `trace_run` VALUES (1,'71bdc017-6dc6-412f-a703-3671a38f6b71','AGENT_CHAT',3,'异常解读助手','请结合图谱上下文介绍这个合同：关键属性、与周边实体的关系，以及值得关注的问题。',NULL,'ERROR','尚未配置可用的对话模型，请管理员到「系统管理 → 模型配置」添加并设为默认',19,0,0,1,1,'admin','2026-12-26 05:05:28');
/*!40000 ALTER TABLE `trace_run` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `trace_span`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `trace_span` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `trace_id` varchar(48) NOT NULL,
  `span_id` varchar(48) NOT NULL,
  `parent_span` varchar(48) DEFAULT NULL,
  `kind` varchar(24) NOT NULL,
  `name` varchar(128) NOT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'OK',
  `start_ms` int NOT NULL DEFAULT '0',
  `duration_ms` int NOT NULL DEFAULT '0',
  `detail_json` text,
  `error_msg` varchar(500) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_trace_span` (`trace_id`,`span_id`),
  KEY `idx_span_trace` (`trace_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运行追踪：阶段 span';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `trace_span`
--

LOCK TABLES `trace_span` WRITE;
/*!40000 ALTER TABLE `trace_span` DISABLE KEYS */;
INSERT INTO `trace_span` VALUES (1,'71bdc017-6dc6-412f-a703-3671a38f6b71','9625292a-7337-4855-b40b-2b405b54bc6b',NULL,'ONT_RETRIEVE','本体召回 · 图谱种子邻域','OK',11,6,'{\"mode\":\"SEED\",\"seedDomainId\":2,\"seedCount\":1,\"seedInstanceIds\":[16],\"seedNames\":[\"设备采购合同\"],\"scene\":\"INSTANCE\",\"instances\":9,\"edges\":10}',NULL,'2026-12-26 05:05:28');
/*!40000 ALTER TABLE `trace_span` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `workflow_approval`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `workflow_approval` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL,
  `workflow_id` bigint NOT NULL,
  `node_id` varchar(40) NOT NULL,
  `node_label` varchar(64) DEFAULT NULL,
  `role_code` varchar(40) NOT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'PENDING',
  `comment` varchar(500) DEFAULT NULL,
  `approver_id` bigint DEFAULT NULL,
  `approver_name` varchar(64) DEFAULT NULL,
  `decided_at` datetime DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_wf_approval_run` (`run_id`),
  KEY `idx_wf_approval_status` (`status`,`role_code`),
  KEY `idx_wf_approval_workflow` (`workflow_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工作流人工审批任务';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `workflow_approval`
--

LOCK TABLES `workflow_approval` WRITE;
/*!40000 ALTER TABLE `workflow_approval` DISABLE KEYS */;
/*!40000 ALTER TABLE `workflow_approval` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `workflow_def`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `workflow_def` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `org_id` bigint NOT NULL DEFAULT '0' COMMENT '所属组织（数据范围过滤用）',
  `code` varchar(64) NOT NULL COMMENT '工作流编码（全局唯一，开放 API 路径用）',
  `name` varchar(64) NOT NULL COMMENT '工作流名称',
  `description` varchar(500) DEFAULT NULL COMMENT '简介',
  `graph_json` mediumtext COMMENT 'DAG 图 JSON：{nodes:[{id,type,label,x,y,config}],edges:[{id,source,target,sourceHandle,targetHandle}]}',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0草稿 1已发布 2已停用',
  `api_key` varchar(64) DEFAULT NULL COMMENT '开放 API 调用密钥（发布时生成，可重置）',
  `created_by` bigint DEFAULT NULL COMMENT '创建人 user_id',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_workflow_code` (`code`),
  KEY `idx_workflow_org` (`org_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工作流定义（DAG 编排）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `workflow_def`
--

LOCK TABLES `workflow_def` WRITE;
/*!40000 ALTER TABLE `workflow_def` DISABLE KEYS */;
INSERT INTO `workflow_def` VALUES (1,1,'contract-risk-flow','合同风险分析（演示）','知识库检索 + 本体检索 → 大模型综合分析 → 按是否涉及异常走不同输出分支','{\"nodes\":[{\"id\":\"start\",\"type\":\"start\",\"label\":\"开始\",\"x\":40.0,\"y\":240.0,\"config\":{}},{\"id\":\"kb_1\",\"type\":\"kb\",\"label\":\"知识库检索\",\"x\":250.0,\"y\":120.0,\"config\":{\"query\":\"{{start.question}}\",\"kbIds\":[],\"topK\":4}},{\"id\":\"ont_1\",\"type\":\"ont\",\"label\":\"本体检索\",\"x\":250.0,\"y\":350.0,\"config\":{\"query\":\"{{start.question}}\",\"domainIds\":[],\"limit\":12}},{\"id\":\"llm_1\",\"type\":\"llm\",\"label\":\"综合分析\",\"x\":500.0,\"y\":235.0,\"config\":{\"systemPrompt\":\"你是企业合同审查助手，负责依据制度资料与合同业务数据审查合同风险。\\n1. 只依据提供的参考资料与本体知识回答，不要编造；\\n2. 引用参考资料时在句末标注 [n]；涉及异常时说明涉及合同、条款与依据制度；\\n3. 输出纯文本，分条用 1. 2. 或 - 开头。\",\"userPrompt\":\"请分析：{{start.question}}\",\"contextMode\":\"auto\"}},{\"id\":\"cond_1\",\"type\":\"condition\",\"label\":\"是否涉及异常\",\"x\":760.0,\"y\":235.0,\"config\":{\"left\":\"{{llm_1.text}}\",\"operator\":\"CONTAINS\",\"right\":\"异常\"}},{\"id\":\"out_yes\",\"type\":\"output\",\"label\":\"输出-异常提示\",\"x\":1010.0,\"y\":130.0,\"config\":{\"template\":\"{{llm_1.text}}\\n\\n【流程提示】本次分析涉及异常，请重点核对相关合同条款与制度依据。\"}},{\"id\":\"out_no\",\"type\":\"output\",\"label\":\"输出-常规结论\",\"x\":1010.0,\"y\":340.0,\"config\":{\"template\":\"{{llm_1.text}}\"}}],\"edges\":[{\"id\":\"e1\",\"source\":\"start\",\"target\":\"kb_1\"},{\"id\":\"e2\",\"source\":\"start\",\"target\":\"ont_1\"},{\"id\":\"e3\",\"source\":\"kb_1\",\"target\":\"llm_1\"},{\"id\":\"e4\",\"source\":\"ont_1\",\"target\":\"llm_1\"},{\"id\":\"e5\",\"source\":\"llm_1\",\"target\":\"cond_1\"},{\"id\":\"e6\",\"source\":\"cond_1\",\"target\":\"out_yes\",\"sourceHandle\":\"true\"},{\"id\":\"e7\",\"source\":\"cond_1\",\"target\":\"out_no\",\"sourceHandle\":\"false\"}]}',0,NULL,1,'2026-12-26 04:48:17','2026-12-26 04:48:17');
/*!40000 ALTER TABLE `workflow_def` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `workflow_run`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `workflow_run` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `workflow_id` bigint NOT NULL COMMENT '工作流 id',
  `workflow_name` varchar(64) NOT NULL COMMENT '工作流名称快照',
  `user_id` bigint DEFAULT NULL COMMENT '执行人 user_id（开放 API 为工作流创建人）',
  `org_id` bigint DEFAULT NULL COMMENT '所属组织',
  `source` varchar(16) NOT NULL DEFAULT 'PAGE' COMMENT 'PAGE 页面试运行 / API 开放接口',
  `input_json` text COMMENT '输入 JSON：{question, inputs}',
  `output_text` mediumtext COMMENT '最终输出文本',
  `status` varchar(16) NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS / ERROR',
  `error_msg` varchar(1000) DEFAULT NULL COMMENT '失败原因（含出错节点）',
  `node_runs_json` mediumtext COMMENT '逐节点执行明细 JSON 数组',
  `duration_ms` int DEFAULT NULL COMMENT '总耗时（毫秒）',
  `prompt_tokens` int DEFAULT NULL COMMENT '模型输入 tokens 合计',
  `completion_tokens` int DEFAULT NULL COMMENT '模型输出 tokens 合计',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `resume_json` mediumtext COMMENT '审批暂停时的执行上下文快照',
  `current_node` varchar(40) DEFAULT NULL COMMENT '暂停所在的审批节点 id',
  `submitter_id` bigint DEFAULT NULL COMMENT '运行发起人 user_id',
  PRIMARY KEY (`id`),
  KEY `idx_wf_run_workflow` (`workflow_id`),
  KEY `idx_wf_run_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='工作流运行记录';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `workflow_run`
--

LOCK TABLES `workflow_run` WRITE;
/*!40000 ALTER TABLE `workflow_run` DISABLE KEYS */;
/*!40000 ALTER TABLE `workflow_run` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Current Database: `contract_db`
--

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `contract_db` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci */ /*!80016 DEFAULT ENCRYPTION='N' */;

USE `contract_db`;

--
-- Table structure for table `bid_project`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `bid_project` (
  `bid_no` varchar(32) NOT NULL COMMENT '招标编号（业务主键）',
  `project_name` varchar(128) NOT NULL COMMENT '项目名称',
  `budget` varchar(32) DEFAULT NULL COMMENT '预算金额',
  `bid_method` varchar(32) DEFAULT NULL COMMENT '招标方式',
  `winner` varchar(128) DEFAULT NULL COMMENT '中标方',
  PRIMARY KEY (`bid_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='招标项目表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `bid_project`
--

LOCK TABLES `bid_project` WRITE;
/*!40000 ALTER TABLE `bid_project` DISABLE KEYS */;
INSERT INTO `bid_project` VALUES ('ZB-2026-007','2026年设备采购招标项目','900万元','公开招标','华信机电有限公司');
INSERT INTO `bid_project` VALUES ('ZB-2026-011','厂区改造工程招标项目','1300万元','公开招标','恒远建设集团有限公司');
/*!40000 ALTER TABLE `bid_project` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `contract`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `contract` (
  `contract_code` varchar(32) NOT NULL COMMENT '合同编号（业务主键）',
  `contract_name` varchar(128) NOT NULL COMMENT '合同名称',
  `contract_type` varchar(32) NOT NULL COMMENT '合同类型：采购合同/施工合同等',
  `amount` varchar(32) NOT NULL COMMENT '合同金额',
  `sign_date` date NOT NULL COMMENT '签订日期',
  PRIMARY KEY (`contract_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='合同表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `contract`
--

LOCK TABLES `contract` WRITE;
/*!40000 ALTER TABLE `contract` DISABLE KEYS */;
INSERT INTO `contract` VALUES ('HT-2026-018','设备采购合同','采购合同','860万元','2026-03-12');
INSERT INTO `contract` VALUES ('HT-2026-021','厂区改造施工合同','施工合同','1250万元','2026-04-02');
/*!40000 ALTER TABLE `contract` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `contract_clause`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `contract_clause` (
  `clause_code` varchar(32) NOT NULL COMMENT '条款编码（业务主键）',
  `clause_name` varchar(128) NOT NULL COMMENT '条款名称',
  `contract_code` varchar(32) NOT NULL COMMENT '所属合同编号（contract.contract_code）',
  `content` varchar(500) DEFAULT NULL COMMENT '约定内容',
  `prepay_ratio` decimal(6,2) DEFAULT NULL COMMENT '预付款比例（%，结构化字段，供指标规则比较）',
  `warranty_months` int DEFAULT NULL COMMENT '质保期（月，结构化字段，供指标规则比较）',
  `penalty_daily_rate` decimal(6,4) DEFAULT NULL COMMENT '逾期违约金日比例（%，结构化字段，供指标规则比较）',
  PRIMARY KEY (`clause_code`),
  KEY `idx_clause_contract` (`contract_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='合同条款表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `contract_clause`
--

LOCK TABLES `contract_clause` WRITE;
/*!40000 ALTER TABLE `contract_clause` DISABLE KEYS */;
INSERT INTO `contract_clause` VALUES ('CL-001','预付款条款（设备采购合同）','HT-2026-018','合同签订后3日内预付合同总额40%',40.00,NULL,NULL);
INSERT INTO `contract_clause` VALUES ('CL-002','质保条款（设备采购合同）','HT-2026-018','质保期1年，质保金5%',NULL,12,NULL);
INSERT INTO `contract_clause` VALUES ('CL-003','违约金条款（厂区改造施工合同）','HT-2026-021','逾期竣工每日按合同总额0.1%支付违约金',NULL,NULL,0.1000);
/*!40000 ALTER TABLE `contract_clause` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `contract_party`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `contract_party` (
  `contract_code` varchar(32) NOT NULL COMMENT '合同编号',
  `party_code` varchar(32) NOT NULL COMMENT '相对方编码',
  PRIMARY KEY (`contract_code`,`party_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='合同签约方关系';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `contract_party`
--

LOCK TABLES `contract_party` WRITE;
/*!40000 ALTER TABLE `contract_party` DISABLE KEYS */;
INSERT INTO `contract_party` VALUES ('HT-2026-018','P001');
INSERT INTO `contract_party` VALUES ('HT-2026-021','P002');
/*!40000 ALTER TABLE `contract_party` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `contract_project`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `contract_project` (
  `contract_code` varchar(32) NOT NULL COMMENT '合同编号',
  `project_bid_no` varchar(32) NOT NULL COMMENT '招标编号',
  PRIMARY KEY (`contract_code`,`project_bid_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='合同对应招标项目关系';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `contract_project`
--

LOCK TABLES `contract_project` WRITE;
/*!40000 ALTER TABLE `contract_project` DISABLE KEYS */;
INSERT INTO `contract_project` VALUES ('HT-2026-018','ZB-2026-007');
INSERT INTO `contract_project` VALUES ('HT-2026-021','ZB-2026-011');
/*!40000 ALTER TABLE `contract_project` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `party`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `party` (
  `party_code` varchar(32) NOT NULL COMMENT '相对方编码（业务主键）',
  `party_name` varchar(128) NOT NULL COMMENT '相对方名称',
  `credit_code` varchar(32) DEFAULT NULL COMMENT '统一社会信用代码',
  `capital` varchar(32) DEFAULT NULL COMMENT '注册资本',
  `qualification` varchar(128) DEFAULT NULL COMMENT '资质',
  `contact` varchar(32) DEFAULT NULL COMMENT '联系人',
  `phone` varchar(32) DEFAULT NULL COMMENT '联系电话',
  `risk_level` varchar(16) DEFAULT NULL COMMENT '风险等级：高/中/低',
  PRIMARY KEY (`party_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='合同相对方表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `party`
--

LOCK TABLES `party` WRITE;
/*!40000 ALTER TABLE `party` DISABLE KEYS */;
INSERT INTO `party` VALUES ('P001','华信机电有限公司','91320000MA1X8K2P7Q','2000万元',NULL,'刘强','0512-66881234','中');
INSERT INTO `party` VALUES ('P002','恒远建设集团有限公司','91320000MA1W3T9L5N','8000万元','建筑工程施工总承包一级',NULL,NULL,'低');
INSERT INTO `party` VALUES ('P003','鑫达商贸有限公司','91320000MA1Y6R4M2D','500万元',NULL,'刘强','0512-66881234','高');
/*!40000 ALTER TABLE `party` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `party_project`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `party_project` (
  `party_code` varchar(32) NOT NULL COMMENT '相对方编码',
  `project_bid_no` varchar(32) NOT NULL COMMENT '招标编号',
  PRIMARY KEY (`party_code`,`project_bid_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='相对方参与投标关系';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `party_project`
--

LOCK TABLES `party_project` WRITE;
/*!40000 ALTER TABLE `party_project` DISABLE KEYS */;
INSERT INTO `party_project` VALUES ('P001','ZB-2026-007');
INSERT INTO `party_project` VALUES ('P002','ZB-2026-011');
INSERT INTO `party_project` VALUES ('P003','ZB-2026-007');
/*!40000 ALTER TABLE `party_project` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `policy`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `policy` (
  `policy_code` varchar(32) NOT NULL COMMENT '制度编码（业务主键）',
  `policy_name` varchar(128) NOT NULL COMMENT '制度名称',
  `doc_no` varchar(64) DEFAULT NULL COMMENT '文号',
  PRIMARY KEY (`policy_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='管理制度表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `policy`
--

LOCK TABLES `policy` WRITE;
/*!40000 ALTER TABLE `policy` DISABLE KEYS */;
INSERT INTO `policy` VALUES ('PO-001','合同管理办法','HT-GL-001');
INSERT INTO `policy` VALUES ('PO-002','招标采购管理办法','ZB-GL-002');
/*!40000 ALTER TABLE `policy` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-31  1:14:19
