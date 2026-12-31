# AI Platform（自研 · 一点点累积升级）

一套按模块长出来的 AI 平台：**本体管理 → 知识库/RAG → 智能体 → 工具/MCP**，底座带 **组织 / 用户 / 角色 / 权限点（RBAC）**。
当前完成：**M0 本体管理** + **M0.5 组织权限** + **M1 知识库 / RAG（BM25 + 向量混合检索，向量服务 Docker 本地部署 `bge-small-zh-v1.5`，流式问答）** + **M2 智能体（配置 + 知识库/本体联合召回 + 多轮会话 + SSE 流式输出）** + **M3 工具（内置 kb_search / ont_search + 配置化 HTTP 工具 + 智能体 function calling + 人工引用模式）** + **M4 工作流（DAG 画布编排：开始 / 知识库检索 / 本体检索 / 工具 / LLM / 条件分支 / 输出，发布 + 开放 API Key 调用；二期：节点失败重试、多条件组合、撤销重做、导入导出 JSON、自动布局、工作流型智能体；P0 后端：循环 `loop` / 并行 `parallel` 容器节点与子流程、跨线程上下文/追踪传播；P1 前端：循环 / 并行节点面板、子画布下钻编辑与运行明细递归树；P2：容器内审批断点续跑、画布节点复制粘贴）** + **M5 可观测（运行追踪 trace/span + 效果评测集 / 批量运行 / 指标）**。

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Spring Boot 3.3.5 · Java 17 · MyBatis 3 · Maven |
| 存储 | MySQL 8（元模型 + 权限 + 知识库 + 切片向量 BLOB）· Neo4j 5.26（图）· Redis 7.4（图缓存 + token 黑名单）· MinIO（知识库源文件，S3 兼容，端口 9000 / 控制台 9001） |
| 向量服务 | 独立 Docker 容器 `ai-platform-embedding`（Node 20 + `@xenova/transformers` + `Xenova/bge-small-zh-v1.5` 量化模型，512 维，OpenAI 兼容 `/v1/embeddings`，端口 8090）；免费本地推理、数据不出本机 |
| 认证 | 自签 JWT（HS256，无第三方 JWT 库；access + refresh 双令牌）· BCrypt 密码哈希 · 接口级 `@RequirePerm` 权限校验 · 登录失败临时锁定 |
| 前端 | Vue 3 · Vite 6 · Element Plus · Vue Flow（`@vue-flow/core`，工作流画布）· Canvas 自绘 3D 力导向图谱（无 3D / 图表库依赖；@antv/g6 保留未用） |

## 目录

```
ai-platform/
├─ backend/              Spring Boot 后端（端口 8080）
├─ frontend/             Vue 3 前端（端口 5173）
├─ sql/init.sql          M0 本体 5 张表
├─ sql/02_rbac.sql       M0.5 组织权限 6 张表
├─ sql/03_kb.sql         M1 知识库 3 张表（kb_base / kb_document / kb_chunk）+ knowledge:edit 权限点
├─ sql/04_ai_model.sql   对话模型配置表（ai_model）+ system:ai 权限点
├─ sql/05_ont_datasource.sql  本体数据源/映射/同步日志 3 表 + ont_instance/ont_edge 加 external_key
├─ sql/06_ont_sync_cleanup.sql 映射清理策略：ont_mapping.cleanup_missing、同步记录归属 mapping_id、ont_sync_log.deleted_cnt（增量，可重复执行）
├─ sql/07_risk_db_demo.sql     风险库演示业务库 risk_db（6 表 + 1 视图 + 演示数据，供数据源/SQL 映射手动配置演练）
├─ sql/08_agent.sql      M2 智能体 3 张表（agent / agent_conversation / agent_message）+ agent:view / agent:edit 权限点
├─ sql/09_tool.sql       M3 工具 2 张表（tool_def / tool_call_log）+ agent.tool_ids / agent_message.tool_calls_json 增量列 + tool:edit 权限点
├─ sql/10_tool_manual.sql  工具人工引用：agent.tool_mode / tool_call_log.trigger_source / agent_message.ref_tool_ids 增量列（可重复执行）
├─ sql/11_agent_multi_domain.sql  智能体多本体域绑定：agent.domain_ids 增量列 + 旧 domain_id 回填（可重复执行；后端启动时也会自动补列）
├─ sql/12_contract_db_demo.sql     合同审查演示业务库 contract_db（5 主表 + 4 关系表 + 演示数据，纯业务数据、含条款结构化数值字段，不含异常表；供合同域数据源/SQL 映射同步；后端首次启动自动执行，也可手动执行）
├─ sql/13_review_rule.sql          审查指标规则表 review_rule（按对象属性阈值判定异常并生成异常实例/关系；后端启动自动建表，也可手动执行）
├─ sql/22_review_rule_extended.sql  review_rule 扩展：value_type（NUMERIC/TEXT/CROSS_FIELD）/ text_value / compare_field / fix_field / fix_value（后端启动自动补列，也可手动执行）
├─ sql/23_kb_source_file.sql        知识库源文件存储：kb_document.storage_key / file_hash 增量列（幂等，后端启动自动补列）
├─ sql/24_mcp.sql                   MCP 服务注册与工具同步：mcp_server 表 + tool_def.server_id / remote_name 增量列 + tool:mcp 权限点（幂等，后端启动自动建表/补列）
├─ sql/25_eval_judge_feedback.sql   P2 评测补齐：eval_result judge/human 列、eval_run 汇总列、ai_feedback 表（幂等，后端启动自动建表/补列）
├─ sql/26_p3_orchestration.sql      P3 会话摘要：agent_conversation.summary / summary_msg_count 增量列（幂等，后端启动自动补列；subflow 与 AGENT 工具零 DDL）
├─ sql/27_p4_prompt_skill.sql       P4 提示词管理与 Skill 打包：ai_prompt / ai_prompt_version 两表 + prompt:view / prompt:edit 权限点（幂等，后端启动自动建表/授权/写入 5 条演示模板）
├─ sql/14_workflow.sql              M4 工作流 2 张表（workflow_def / workflow_run）+ workflow:view / workflow:edit 权限点（后端启动也会自动建表/补权限）
├─ embedding-service/    本地向量与重排服务（Docker：Node 20 + transformers.js + bge-small-zh-v1.5 向量 / bge-reranker-base 重排，端口 8090）
├─ mcp-demo/             演示 MCP 服务（Node 零依赖 Streamable HTTP，端口 18090：风险矩阵定级 / 四则运算 / 日期天数差；`POST /mcp`、`GET /health`）
├─ sql/15_agent_workflow.sql        M4 二期工作流型智能体：agent.workflow_id 增量列（幂等，后端启动自动补列）
├─ sql/17_observe_eval.sql          M5 运行追踪（trace_run / trace_span）+ 效果评测（eval_dataset / eval_case / eval_run / eval_result）6 表 + 权限点（后端启动自动建表）
├─ sql/16_kb_embedding.sql          M1 向量召回：kb_chunk.embedding / embedding_model / embedding_dim 增量列（幂等，后端启动自动补列）
├─ start-backend.bat     一键启动后端
├─ start-frontend.bat    一键启动前端
└─ README.md
```

## 基础设施（Docker Desktop）

| 组件 | 容器 | 端口 | 凭据 |
|---|---|---|---|
| MySQL | `mysql-dev` | 3306 | root / 123456 |
| Redis | `redis-dev` | 6379 | 密码 123456 |
| Neo4j | `neo4j-dev` | 7474 / 7687 | neo4j / neo4j123456 |
| 向量服务 | `ai-platform-embedding` | 8090 | 无鉴权（本机 8090，`/health` 探活）；`/v1/embeddings` 向量 + `/v1/rerank` 交叉编码重排 |

向量服务镜像 `ai-platform-embedding:local`（约 1.2GB + 命名卷模型，含模型缓存卷 `ai-platform-embedding-models`），首次构建/启动（镜像已存在可直接 `docker start ai-platform-embedding`）：

```bash
cd 代码\ai-platform\embedding-service
docker pull docker.m.daocloud.io/library/node:20-bookworm-slim
docker build --build-arg BASE_IMAGE=docker.m.daocloud.io/library/node:20-bookworm-slim -t ai-platform-embedding:local .
docker run -d --name ai-platform-embedding --restart unless-stopped ^
  -p 8090:8090 -v ai-platform-embedding-models:/app/models ai-platform-embedding:local
```

> 首次启动会从 `hf-mirror.com` 下载两个量化 ONNX 模型并缓存到命名卷：向量模型 `Xenova/bge-small-zh-v1.5`（约 24MB，启动数秒就绪）与重排模型 `Xenova/bge-reranker-base`（约 279MB，首次约 3 分钟；缓存后重启约 3 秒加载）。`/health` 返回 `{status:"ready", ready:true, model:"bge-small-zh-v1.5", dim:512, rerank:{enabled, ready, loading, model:"bge-reranker-base", error}}`；`--restart unless-stopped` 保证 Docker Desktop 启动后自动拉起。Docker Hub 被拦时用 `--build-arg BASE_IMAGE=docker.m.daocloud.io/library/node:20-bookworm-slim`（需先 pull）；基础镜像必须用 Debian/glibc（`bookworm-slim`），Alpine/musl 下 onnxruntime-node 会崩溃。容器默认加载两个模型（内存约 0.7~1GB），可通过环境变量 `RERANK_ENABLED=false` 关闭重排、`RERANK_PRELOAD=false` 改为首次请求时才加载；`RERANK_MODEL_ID` / `RERANK_MODEL_NAME` / `RERANK_MAX_LENGTH`（默认 512）/ `RERANK_BATCH_SIZE`（默认 8）可调。`/v1/rerank` 为 Cohere / Jina 兼容协议：请求 `{model, query, documents:[string], top_n?}`，响应 `{model, results:[{index, relevance_score}], usage, duration_ms}`（最多 64 条文档，单条截断 4000 字；本机 CPU 12 条约 1.5~2s、20 条约 3s）。

Neo4j 容器如果没起（镜像源：`docker.m.daocloud.io/library/neo4j:5.26.0`）：

```bash
docker run -d --name neo4j-dev -p 7474:7474 -p 7687:7687 ^
  -e NEO4J_AUTH=neo4j/neo4j123456 ^
  -e NEO4J_server_memory_heap_max__size=512m ^
  -e NEO4J_server_memory_pagecache_size=256m neo4j:5.26.0
```

初始化数据库（只需一次；按顺序执行）：

```bash
docker cp sql\init.sql mysql-dev:/tmp/init.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/init.sql"
docker cp sql\02_rbac.sql mysql-dev:/tmp/02_rbac.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/02_rbac.sql"
docker cp sql\03_kb.sql mysql-dev:/tmp/03_kb.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/03_kb.sql"
docker cp sql\04_ai_model.sql mysql-dev:/tmp/04_ai_model.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/04_ai_model.sql"
docker cp sql\05_ont_datasource.sql mysql-dev:/tmp/05_ont_datasource.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/05_ont_datasource.sql"
docker cp sql\06_ont_sync_cleanup.sql mysql-dev:/tmp/06_ont_sync_cleanup.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/06_ont_sync_cleanup.sql"
docker cp sql\08_agent.sql mysql-dev:/tmp/08_agent.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/08_agent.sql"
docker cp sql\09_tool.sql mysql-dev:/tmp/09_tool.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/09_tool.sql"
docker cp sql\10_tool_manual.sql mysql-dev:/tmp/10_tool_manual.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/10_tool_manual.sql"
docker cp sql\11_agent_multi_domain.sql mysql-dev:/tmp/11_agent_multi_domain.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/11_agent_multi_domain.sql"
docker cp sql\14_workflow.sql mysql-dev:/tmp/14_workflow.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/14_workflow.sql"
docker cp sql\15_agent_workflow.sql mysql-dev:/tmp/15_agent_workflow.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/15_agent_workflow.sql"
docker cp sql\16_kb_embedding.sql mysql-dev:/tmp/16_kb_embedding.sql
docker exec mysql-dev mysql -uroot -p123456 --default-character-set=utf8mb4 -e "source /tmp/16_kb_embedding.sql"
```

> `04_ai_model.sql` / `08_agent.sql` / `09_tool.sql` / `10_tool_manual.sql` / `11_agent_multi_domain.sql` / `14_workflow.sql` / `15_agent_workflow.sql` / `16_kb_embedding.sql` / `17_observe_eval.sql` 均带 `CREATE TABLE IF NOT EXISTS`、`information_schema` 判断的增量列与幂等授权，可重复执行；`07_risk_db_demo.sql` 按需执行（会重建 `risk_db` 演示数据）；`12_contract_db_demo.sql` 由后端首次启动在 `contract_db` 不存在时自动执行（`CREATE TABLE IF NOT EXISTS` + `INSERT IGNORE`，可重复执行）；`13_review_rule.sql` 由后端启动自动建表（`CREATE TABLE IF NOT EXISTS`）；`22_review_rule_extended.sql` 由后端启动自动补 `value_type` / `text_value` / `compare_field` / `fix_field` / `fix_value`（幂等，可重复执行）。内置工具 `kb_search / ont_search`、`tool:edit` / `workflow:view` / `workflow:edit` 角色授权、`workflow_def` / `workflow_run` 表与演示工作流 `contract-risk-flow` 也会在后端启动时幂等补齐（按需执行 `14_workflow.sql` 亦可）；`observe:view` / `eval:view` / `eval:edit` 权限点及授权、`trace_*` / `eval_*` 六表由后端启动自动补齐（按需执行 `17_observe_eval.sql` 亦可）。

## 启动

1. 确认 Docker Desktop 里 `mysql-dev`、`redis-dev`、`neo4j-dev`、`ai-platform-embedding`（向量服务，8090）都是 Up 状态（容器未建过时见上面「基础设施」构建/运行命令）
2. 双击 `start-backend.bat`（JDK 17 + 环境变量都在脚本里）
3. 双击 `start-frontend.bat`
4. 浏览器打开 **http://localhost:5173/ai-platform/**，用演示账号登录

> 部署路径统一为子路径 `/ai-platform/`（`vite.config.js` 的 `base: '/ai-platform/'`）：前端资源、`api/http.js`、`api/stream.js` 的接口前缀都取 `import.meta.env.BASE_URL`，路由用 `createWebHistory(import.meta.env.BASE_URL)`；本地 dev 代理 `/ai-platform/api` → `http://localhost:8080`（去掉前缀）。线上 nginx 监听 18081（容器内 80），dist 挂载到 `/usr/share/nginx/html/ai-platform`：`/ai-platform/api/` 反代到 `http://10.8.160.13:18080/api/`，`/ai-platform/` 静态资源 + history 回退 `/ai-platform/index.html`，`/` 302 到 `/ai-platform/`；配置带 `absolute_redirect off`（避免容器 80 映射到宿主 18081 后重定向丢端口）。

> 向量服务配置在 `app.embedding.*`：`EMBEDDING_ENABLED`（默认 true）、`EMBEDDING_BASE_URL`（默认 `http://localhost:8090`）、`EMBEDDING_MODEL`（默认 `bge-small-zh-v1.5`，与已存向量按模型名匹配）、`EMBEDDING_API_KEY`（可选，非空时带 `Authorization: Bearer`）、`timeout-seconds`（默认 30）、`batch-size`（默认 16）、`min-score`（默认 0.0）；流式输出线程池 `app.stream.pool-size`（默认 8）。向量服务不可用时检索自动回退 BM25、上传文档照常落库（启动/上传时生成向量失败仅告警日志），服务恢复后点知识库页「重建向量」或重启后端自动补齐。
> 密码走环境变量（`MYSQL_PASSWORD` / `NEO4J_PASSWORD` / `REDIS_PASSWORD`），不写进 yml；JWT 密钥可用 `JWT_SECRET` 覆盖（默认值仅供本地）；敏感配置（数据源密码、工具请求头）加密密钥 `ONT_SYNC_SECRET`；HTTP 工具出网白名单 `TOOL_HTTP_ALLOWED_HOSTS`；BM25 词表扩展 `BM25_EXTRA_STOPWORDS` / `BM25_EXTRA_SYNONYMS`。
> 用 IDEA 启动后端时：Project SDK 选 JDK 17，Run Configuration 里加这三个环境变量。

## 演示账号（首次启动自动写入）

| 账号 | 密码 | 角色 | 组织 | 数据范围 | 能看到什么 |
|---|---|---|---|---|---|
| `admin` | `[独立随机口令]` | 超级管理员 | 集团总部 | 全部数据 | 全部菜单 + 系统管理，可编辑本体 |
| `chenguanli` | `[独立随机口令]` | 组织管理员 | 发电部 | 本组织及下级 | 只能看发电部及下级的用户；无组织管理、角色管理菜单 |
| `wangxin` | `[独立随机口令]` | 本体建模师 | 发电部 | 本组织及下级 | 可编辑本体，无任何系统管理菜单 |
| `zhangjianmo` | `[独立随机口令]` | 本体建模师 | 燃料管理部 | 本组织及下级 | 同上 |
| `lifangke` | `[独立随机口令]` | 只读访客 | 财务部 | 本组织 | 只能看，本体编辑按钮全部隐藏，写接口返回 403 |

> 交付副本不沿用原密码，演示管理员使用启动时生成的 DEMO_LOGIN。

角色 / 权限点 / 数据范围设计见 `docs/权限设计.md`。

## 存储分工

- **MySQL 是权威数据源**：本体 9 张表（`ont_*` 8 张含数据源/映射/同步日志 + 审查指标规则 `review_rule`）+ 权限 6 张表（`sys_org` / `sys_user` / `sys_role` / `sys_user_role` / `sys_permission` / `sys_role_permission`）。
- **Neo4j 是图索引**：实例 → 节点 `(:OntInstance {id, domainId, typeCode, name, color, props})`；边 → 关系 `(:OntInstance)-[:ONT_EDGE {id, relationCode, relationName}]->(:OntInstance)`。写 MySQL 的同时双写 Neo4j；对账用 `POST /api/ontology/graph/reindex?domainId=1` 从 MySQL 全量重建。
- **Redis**：① 缓存图查询 key `ont:graph:{domainId}`，TTL 300s，写操作即时失效；② 退出登录 / 轮换的 token 黑名单 key `auth:blacklist:{jti}`（access 与 refresh 均支持）；③ 登录失败计数 key `auth:login:fail:{username}`（达到阈值锁定 `app.auth.login-lock-minutes` 分钟，成功登录清零）。Redis 挂了自动降级（黑名单/锁定放行）。

首次启动若无数据，自动写入演示本体「**企业风险管理**」：4 个对象类型、3 个关系类型、15 个实例、12 条边；以及上面的组织 / 权限 / 角色 / 账号。
M1 首次启动还会写入演示知识库「**风险管理制度库（演示）**」，内置一份示例制度（8 个切片，含 2 个表格），打开知识库页即可看到切片与检索效果。

启动时还会幂等补齐**合同审查演示数据**（已存在则跳过）：本体域「**合同管理**」（合同 / 相对方 / 招标项目 / 条款 / 异常 / 制度 6 类对象、7 类关系；外部业务实例与边**由数据源同步**：演示业务库 `contract_db` + 数据源「合同业务库（演示）」（编码 `contract-db`）+ 9 个 SQL 映射，只同步正常业务数据；**外部异常表已删除，异常全部由 3 条指标规则检测生成**，最终 15 个实例 / 16 条边：外部同步 12 实例 / 10 边 + 规则生成 3 实例 / 6 边）、知识库「**合同审查制度库（演示）**」（示例制度文档 7 个切片，含 1 个表格）、智能体「**合同审查助手**」（绑定合同域 + 合同制度库 + 内置工具、工具模式 AUTO、`topK=4, ontTopK=12`）。提问示例：「设备采购合同有哪些异常？违反了哪些制度？」

**合同域数据源同步说明**：`sql/12_contract_db_demo.sql`（同 `backend/src/main/resources/demo/contract-db.sql`）建独立库 `contract_db`（合同 / 相对方 / 招标项目 / 条款 / 制度 5 张主表 + 4 张关系表，纯业务数据）；`contract_clause` 含结构化数值字段 `prepay_ratio`（预付款比例 %）、`warranty_months`（质保期 月）、`penalty_daily_rate`（违约金日比例 %）；**外部异常表 `contract_anomaly` 及异常关系表 `clause_anomaly` / `party_anomaly` / `anomaly_policy` 已删除**，异常不在外部库预置，全部由本系统指标规则检测生成。后端首次启动若 `contract_db` 不存在会自动执行该脚本，再确保数据源 `contract-db`（JDBC 默认按平台库同主机端口、库名 `contract_db` 推导，可配 `app.contract-demo.jdbc-url` / `CONTRACT_DB_URL` 覆盖；账号密码沿用 `spring.datasource`）与 9 个映射（5 实例 + 4 关系：合同 / 相对方 / 招标项目 / 条款 / 制度 + 签约方 / 参与投标 / 对应项目 / 包含条款）存在，并执行一次全量同步（新建库时也会强制同步）；升级时自动删除旧外部异常表与 4 个外部异常映射（异常 → ANOMALY、命中异常、关联异常、违反制度），清理无 `external_key` 的旧手工实例/边及所有外部同步写入的异常实例（`external_key` 非 `RULE:` 前缀），随后写入 3 条指标规则并检测生成异常。之后修改 `contract_db` 的数据，在「本体管理 → SQL 映射」点「同步」即可刷新（映射 SQL 与风险域一致：先实例后关系；`cleanup_missing` 默认关闭；同步成功后会自动重跑本域启用规则，异常随之新增/更新/清理）。

## 认证与权限（一句话版）

- 除 `/api/auth/login`、`/api/auth/refresh`、`/api/system/health` 外，所有 `/api/**` 都要带 `Authorization: Bearer <access token>`。
- 每个请求实时按 userId 加载角色与权限点，改角色/权限后**无需重新登录**立即生效；退出登录把当前 access + refresh 的 `jti` 写进 Redis 黑名单，旧 token 立刻 401。
- **JWT 双令牌**：登录返回 `{token, refreshToken, user}`；access token 默认 12h（`app.jwt.expire-hours`），refresh token 默认 7 天（`app.jwt.refresh-expire-days`），带 `typ=access/refresh`，refresh token 不能当访问令牌用。`POST /api/auth/refresh {refreshToken}` 换取新的一对 token（旧 refresh 立即拉黑轮换，防重放）；前端 axios 拦截器遇到 401 时自动单飞刷新并重放原请求，刷新失败才清除登录态跳登录页。
- **登录失败锁定**：同一用户名连续失败达到 `app.auth.login-max-failures`（默认 5，大小写不敏感）后锁定 `app.auth.login-lock-minutes`（默认 15 分钟），锁定期间即使密码正确也拒绝（返回剩余等待分钟数）；成功登录 / 修改密码清除计数。计数存 Redis，Redis 不可用时放行（与黑名单一致）。
- 接口权限：`@RequirePerm("xxx")` 标在 Controller 方法或类上，ADMIN 角色放行，其余按 `sys_role_permission` 判断，无权限返回 403。
- 前端：路由守卫按 `meta.perm` 拦页面，侧边菜单按权限过滤，本体页写操作按钮按 `ontology:edit` 隐藏。

## 接口一览（统一返回 `{code, msg, data}`；401 未登录 / 403 无权限）

### 认证
| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/auth/login` | 登录，返回 `{token, refreshToken, user}`（token 为 access token，refreshToken 用于静默续期；user 含角色、权限码、数据范围）；连续失败达阈值后锁定并返回等待时间 |
| POST | `/api/auth/refresh` | 免鉴权；请求体 `{refreshToken}` → 返回新的一对 `{token, refreshToken, user}`；旧 refreshToken 立即失效（轮换），过期 / 已退出 / 类型错误返回 400 |
| POST | `/api/auth/logout` | 退出（当前 access token 拉黑；请求体带 `{refreshToken}` 时一并拉黑 refresh token） |
| GET | `/api/auth/me` | 当前登录用户信息 |
| PUT | `/api/auth/password` | 修改自己的密码（原密码 + 新密码） |

### 系统 / 权限
| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/system/health` | 公开 | MySQL / Neo4j / Redis 探活 |
| GET | `/api/system/stats` | 登录即可 | 各表计数（本体 / 知识库 / 智能体 / 工具 / MCP 服务 / 工作流 / 运行记录 / 评测集 / 评测运行 / 反馈赞踩 / 组织用户角色）+ 健康状态 |
| GET | `/api/system/org-tree` | 登录即可 | 组织树（用户管理页筛选用） |
| GET | `/api/system/permissions` | 登录即可 | 全部权限点（角色授权页用） |
| GET/POST | `/api/system/orgs` | `system:org` | 组织树 / 新建组织 |
| PUT/DELETE | `/api/system/orgs/{id}` | `system:org` | 改 / 删（有下级或有用户则拒绝） |
| GET/POST | `/api/system/users` | `system:user` | 用户列表（按数据范围过滤）/ 新建用户 |
| PUT/DELETE | `/api/system/users/{id}` | `system:user` | 改（含角色分配）/ 删（不能删自己与超管） |
| PUT | `/api/system/users/{id}/password` | `system:user` | 重置密码（默认 123456） |
| GET/POST | `/api/system/roles` | `system:role` | 角色列表（带权限点 id、用户数）/ 新建角色 |
| PUT/DELETE | `/api/system/roles/{id}` | `system:role` | 改 + 重新授权 / 删（有用户则拒绝；ADMIN 不可改删） |

### 本体
| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/ontology/domains` | `ontology:view` | 域列表 |
| POST/PUT/DELETE | `/api/ontology/domains...` | `ontology:edit` | 新建 / 改 / 删域（级联清图） |
| GET/POST | `/api/ontology/object-types?domainId=` | view / edit | 对象类型列表 / 新建 |
| PUT/DELETE | `/api/ontology/object-types/{id}` | `ontology:edit` | 改（同步节点颜色）/ 删（有实例则拒绝） |
| GET/POST | `/api/ontology/relation-types?domainId=` | view / edit | 关系类型列表 / 新建（带源/目标类型约束） |
| PUT/DELETE | `/api/ontology/relation-types/{id}` | `ontology:edit` | 改 / 删（级联删边） |
| GET/POST | `/api/ontology/instances?domainId=&typeId=` | view / edit | 实例列表 / 新建（同步 Neo4j 节点） |
| PUT/DELETE | `/api/ontology/instances/{id}` | `ontology:edit` | 改 / 删（连带删边与节点） |
| GET/POST | `/api/ontology/edges?domainId=` | view / edit | 边列表 / 新建（校验源/目标类型匹配） |
| DELETE | `/api/ontology/edges/{id}` | `ontology:edit` | 删边 |
| GET | `/api/ontology/graph?domainId=` | `ontology:view` | 图数据（Neo4j 读，Redis 缓存） |
| POST | `/api/ontology/graph/reindex?domainId=` | `ontology:edit` | 从 MySQL 全量重建图（删域时同时级联清理 `ont_mapping` / `ont_sync_log`） |

### 本体数据源与 SQL 映射（A 方案：数据源 + 字段映射 + 手动同步）
| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET/POST | `/api/ontology/datasources` | view / `ontology:edit` | 数据源列表（不返回密码，只给 `hasPassword` + `mappingCount`）/ 新建（目前仅 MySQL，JDBC URL 需 `jdbc:mysql://` 开头；密码 AES-GCM 加密存 `password_enc`） |
| PUT/DELETE | `/api/ontology/datasources/{id}` | `ontology:edit` | 改（`password` 留空沿用原密码）/ 删（下有映射则拒绝） |
| POST | `/api/ontology/datasources/test` | `ontology:edit` | 测试连接 `{id?, jdbcUrl?, username?, password?}`：字段留空且带 `id` 用库里保存值；返回 `{ok, latencyMs, database?}` 或 `{ok:false, message}` |
| GET | `/api/ontology/mappings?domainId=` | `ontology:view` | 映射列表（带数据源名、目标类型名/编码、上次同步状态） |
| POST/PUT | `/api/ontology/mappings...` | `ontology:edit` | 新建 / 改映射：`kind=INSTANCE` 填 `targetTypeId`(对象类型)、`keyCol`、`nameCol`（选填 `propsCols:{"属性名":"列名"}`）；`kind=EDGE` 填 `targetTypeId`(关系类型)、`srcKeyCol`、`dstKeyCol`。SQL 保存时校验只允许单条只读 SELECT / WITH，禁分号、INTO OUTFILE、FOR UPDATE；可选 `cleanupMissing` 开启源端删除清理 |
| DELETE | `/api/ontology/mappings/{id}` | `ontology:edit` | 删映射（已同步出的实例/边保留） |
| POST | `/api/ontology/mappings/{id}/sync` | `ontology:edit` | 执行映射查询并同步：INSTANCE 按 `(object_type_id, external_key)` 幂等 upsert 实例；EDGE 用 src/dst 业务主键在同域实例里找端点，按 `(relation_type_id, external_key=srcKey->dstKey)` upsert 边；同步写 Neo4j + 清 Redis 图缓存；返回 `{status, total, created, updated, skipped, deleted, deletedEdges, durationMs, errors[]}`，行级问题（缺主键、找不到端点、自连）记入 `errors` 并跳过；查询失败记 FAILED 日志并返回 400 |
| GET | `/api/ontology/mappings/{id}/logs?limit=20` | `ontology:view` | 最近同步日志（`ont_sync_log`：状态、总行数、新增/更新/跳过/清理、错误、耗时） |

同步口径：幂等键 `external_key` 只对映射同步创建的实例/边生效（手工创建的为 NULL）；查询超时默认 30s、最多 5 万行（`app.ont-sync.*`）。数据源密码加密密钥 `app.ont-sync.secret`（环境变量 `ONT_SYNC_SECRET`，有本地默认值，部署前覆盖）。

源端删除清理（`cleanupMissing=true`，默认关闭，在映射弹窗里勾选）：
- 仅在该次同步**查询成功**后执行；查询失败不清理
- 只删除 `external_key 非空 AND mapping_id=当前映射` 的记录（`mapping_id` 记录最近一次由哪个映射同步写入）；**手工创建的实例/边两个字段都是 NULL，永远不会被清理**；其它映射同步的数据也不会被误删；早于 06 迁移的旧同步记录 `mapping_id` 为空，需先被同步命中一次补上归属，未被命中前不会被清理
- 实例清理按「对象类型」范围，边清理按「关系类型」范围；清理实例时连带删除其关联边并计入 `deletedEdges`；边映射只删本映射写入的边
- 本次查询返回的行（哪怕因缺端点/自连被跳过）都会记为「仍存在」，不会触发清理
- 清理条数记入返回体 `deleted` / `deletedEdges` 和日志 `deleted_cnt`，消息形如「共 N 行：新增…，更新…，跳过…，清理…」
- 前端页面：本体页工具栏「数据源」抽屉（列表 / 新建 / 编辑 / 测试连接 / 删除，密码留空沿用）与「SQL 映射」抽屉（列表 / 新建编辑 / 同步并展示结果与行级提示 / 同步日志 / 删除）

### 审查指标规则（`review_rule`，第一期：阈值判定异常）

在「本体管理 → 指标规则」抽屉配置规则（如「预付款比例(%) > 30 判为异常」），点「执行检测」扫描本域对象实例并自动生成异常及链路；把「超过多少算异常」改为平台可配置，异常不再依赖外部异常表（合同演示库已删表）。支持三种比较类型：`NUMERIC`（默认，属性与阈值比较）、`TEXT`（属性与目标字符串比较）、`CROSS_FIELD`（同一实例两个属性互相比较）。表结构见 `sql/13_review_rule.sql` + `sql/22_review_rule_extended.sql`（后端启动自动建表/补列）：

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/ontology/review-rules?domainId=` | `ontology:view` | 规则列表（带检测对象类型名称、依据制度名称、最近检测时间与命中数） |
| GET | `/api/ontology/review-rules/fields?domainId=&objectTypeId=` | `ontology:view` | 对象类型实例的属性候选（从 `props_json` 聚合 key，标注是否数值型，数值型排前） |
| POST/PUT | `/api/ontology/review-rules`、`/{id}` | `ontology:edit` | 新建 / 编辑规则：`code`（域内唯一、不可修改，生成异常的外部键前缀）、`name`、`objectTypeId`、`fieldKey`（实例属性名）、`valueType`（`NUMERIC` 默认 / `TEXT` / `CROSS_FIELD`）、`operator`、`threshold` / `threshold2`、`textValue`（TEXT 目标文本）、`compareField`（CROSS_FIELD 对比属性）、`fixField`（修复写入属性，默认 = `fieldKey`）、`fixValue`（TEXT 合规值 / CROSS_FIELD 可覆盖边界值）、`severity`（高/中/低）、`anomalyName` / `anomalyDesc`（支持 `{name} {field} {value} {threshold} {threshold2}` 占位符）、`policyCode`（制度实例 external_key，可空）、`status`。`NUMERIC` 运算符 `GT/GTE/LT/LTE/EQ/BETWEEN`；`TEXT` 用 `EQ/NE/CONTAINS/NOT_CONTAINS/IN/EMPTY/NOT_EMPTY`；`CROSS_FIELD` 用 `GT/GTE/LT/LTE/EQ`。TEXT 必须配 `fixValue` 且该值不能再命中规则；CROSS_FIELD 的 `compareField` 不能等于 `fieldKey` |
| DELETE | `/api/ontology/review-rules/{id}` | `ontology:edit` | 删除规则并清理该规则生成的异常实例及关联边 |
| POST | `/api/ontology/review-rules/{id}/run` | `ontology:edit` | 检测单条规则（停用规则拒绝） |
| POST | `/api/ontology/review-rules/run?domainId=` | `ontology:edit` | 检测本域全部启用规则，返回汇总与每条规则命中明细（`scanned/noValue/hit/created/updated/unchanged/removed/hits/warnings`） |

检测口径：
- `NUMERIC`：只对**数值属性**生效（Number 或纯数字字符串），文本 / 缺失值跳过并计入 `noValue`；比较符支持 `>` `≥` `<` `≤` `=` 与闭区间 `BETWEEN`。`TEXT`：对属性文本与目标字符串比较（`EQ/NE/CONTAINS/NOT_CONTAINS/IN/EMPTY/NOT_EMPTY`），`IN` 用逗号分隔候选；`CROSS_FIELD`：读同一实例 `fieldKey` 与 `compareField` 两个数值属性比较（`GT/GTE/LT/LTE/EQ`），任一缺失计入 `noValue`。
- 命中后在域内编码为 `ANOMALY` 的对象类型下生成异常实例（`external_key = RULE:{code}:{itemKey}`，名称/描述按模板渲染，属性写「异常描述 / 严重程度 / 来源规则 / 实测值 / 阈值 / 命中对象」），并建立 `HIT_ANOMALY`（检测对象 → 异常）与 `VIOLATES`（异常 → 制度，按 `policyCode` 找 `POLICY` 实例）关系，边 `external_key = RULE:{code}:{itemKey}->{dstKey}`；规则生成的实例/边 `mapping_id` 为空，与数据源同步写入的异常互不干扰。
- 再次检测幂等：内容未变跳过；模板/阈值变化则更新描述；此前命中本次不再命中的异常实例及关联边自动清理；`policyCode` 变更时旧的规则 `VIOLATES` 边自动替换；找不到制度实例计入 `warnings` 不中断。
- 触发时机：页面「执行检测 / 检测」按钮；任一映射同步完成后自动重跑本域启用规则（`OntologyMappingService.sync` → `ReviewRuleService.runDomainQuietly`）；后端启动补齐合同演示数据后也会跑一次。停用规则不参与批量检测（已有异常保留）；删除规则会清理其生成的异常。
- 规则依赖域内对象类型 `ANOMALY` 与关系 `HIT_ANOMALY`（检测对象 → 异常）、`VIOLATES`（异常 → 制度）的编码约定；缺结构时检测返回 400 提示，前端抽屉顶部也会提示。
- 前端：本体页工具栏「指标规则」抽屉（规则列表、新建/编辑弹窗、启用开关、执行检测 / 单条检测结果弹窗、删除二次确认提示清理异常）。

### 变更审批与数据修复（`ont_change`：`SCHEMA` 模型变更 / `DATA_FIX` 数据修复）

图谱 / 实例解读回答末尾「采纳为修复建议」→ 由异常推导数据修复项并生成数据修复型变更草稿 → 人工调整后保存 / 提交审批 → 通过后应用属性修复并重跑来源规则（不直接改数据，不产生版本）。历史模型变更（`change_type='SCHEMA'`，通过后发布 `ont_version`）保持不变；脚本 `sql/21_ontology_fix_change.sql`（后端启动 `DataInitializer` 自动幂等补列，无需手动执行）。

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/ontology/versions?domainId=` | `ontology:view` | 版本列表 / 草稿与最新发布快照对比 |
| POST | `/api/ontology/versions/publish` | `ontology:edit` | 直接发布快照（草稿 → 新版本） |
| POST | `/api/ontology/versions/{id}/rollback`、`/archive` | `ontology:edit` | 回滚 / 归档版本；`GET /versions/{id}` 查看冻结快照 |
| GET | `/api/ontology/changes/preview?domainId=` | `ontology:view` | 草稿 vs 最新发布版本 diff |
| GET | `/api/ontology/changes?domainId=` | `ontology:view` | 变更单列表（含 `changeType`、状态、冻结前后值、`fixes`、`canEdit/canApprove/canCancel/canResubmit`） |
| GET | `/api/ontology/changes/roles` | `ontology:view` | 可指定审批角色（持有 `ontology:approve`：ADMIN / MODELER / ORG_ADMIN） |
| POST | `/api/ontology/changes` | `ontology:edit` | 提交模型变更申请：冻结当前草稿快照与 diff，进入 `PENDING` |
| POST | `/api/ontology/changes/{id}/decide` | `ontology:approve` | 通过 / 驳回（驳回与通过均可填意见；审批人角色需匹配提交时指定角色；通过 `SCHEMA` 按冻结快照发布版本，通过 `DATA_FIX` 应用修复） |
| POST | `/api/ontology/changes/{id}/cancel` | `ontology:edit` | 撤回待审批申请（必须为提交人 / 管理员）；退回 `CANCELED`，不影响草稿与数据 |
| POST | `/api/ontology/changes/fix-draft` | `ontology:edit` | **采纳修复建议**：`{domainId, anomalyInstanceId, agentId, agentName, conversationId, suggestion}` → 推导修复项并新建 `DATA_FIX` 草稿；同异常已有 `DRAFT` 则复用并刷新建议原文，已有 `PENDING` 拒绝 |
| PUT | `/api/ontology/changes/{id}/draft` | `ontology:edit` | 编辑草稿（仅 `DRAFT`）：`{changeNote, roleCode, fixes:[{instanceId, field, after}]}`；校验非空、≤128 项、修复值不得与原值相同 |
| POST | `/api/ontology/changes/{id}/submit` | `ontology:edit` | 保存并提交审批（仅 `DRAFT`）：冻结 `fix_json` 与 sha256、记录变更说明与审批角色 → `PENDING` |
| DELETE | `/api/ontology/changes/{id}` | `ontology:edit` | 丢弃草稿（仅 `DRAFT`，提交人 / 管理员）；不触碰实例数据 |
| POST | `/api/ontology/changes/{id}/resubmit` | `ontology:edit` | **一键重提**：仅 `DATA_FIX` 且 `REJECTED/CANCELED`、提交人/管理员、有审批角色与来源异常、同异常无未结束单、当前值 ≠ 冻结修复值时，克隆冻结修复内容生成新 `PENDING` 单（跳过草稿、不重新推导目标值） |

口径与限制：
- 修复项推导：异常实例 `external_key = RULE:{ruleCode}:{itemKey}`（或属性「来源规则」里的规则编码）→ `review_rule` → 经 `HIT_ANOMALY` 边（`dst_instance_id = 异常`）找到命中对象 → 取规则 `fieldKey` 属性当前值 → 按 `valueType` 计算合规值：
  - `NUMERIC`：`GT → threshold`、`GTE → threshold - step`、`LT → threshold`、`LTE → threshold + step`、`EQ / BETWEEN → 区间外`（步长：整数阈值 1，小数按阈值最小精度如 0.05 → 0.01）。
  - `TEXT`：`before` 取当前属性文本，`after` 取规则 `fixValue`，并要求该值不再命中规则（配置时也校验）。
  - `CROSS_FIELD`：读 A=`fieldKey` / B=`compareField` 两个数值属性，改 A 时对齐 B、改 B 时对齐 A（严格不等式再退一步），`fixValue` 可覆盖推导值，`fixField` 决定写入哪个属性；推断出的值同样要不再命中规则。
  非 `ANOMALY` 实例、无来源规则、规则非启用 / 无有效配置均返回 400 拒绝；不做单位换算。
- 审批流：同一域可并存多笔待审批单（`SCHEMA` 仍同域单笔；`DATA_FIX` 可多笔），两类互不阻塞（`countPending` 仅统计 `SCHEMA`）；同一异常同时只允许一个 `DRAFT`/`PENDING` 修复单；状态 `DRAFT → PENDING → APPROVED / REJECTED / CANCELED`（内部 `APPROVING` 并发认领防重复审批）；`PENDING` 后不可再编辑 / 丢弃 / 重复提交，驳回或撤回后数据不变、可再次采纳。对 `REJECTED/CANCELED` 的修复单，前端「一键重提」按冻结内容克隆新单并直接提交；若实例当前值已被改成冻结的修复值则拒绝，需重新采纳再推导。
- 审批通过（`DATA_FIX`）：按提交时冻结的 `fix_json` 更新对应实例属性（数值转 `BigDecimal` 存储），同步 Neo4j 节点并清 Redis 图缓存，随后重跑受影响规则 → 命中消失的异常实例及 `HIT_ANOMALY` 等关联边被清理、规则命中数归零；不生成 `ont_version`，变更记录保留冻结修复项与说明；默认审批意见「已应用修复 N 项并重跑审查规则」。
- 前端：`OntologyAgentDrawer` 回答底部「采纳为修复建议」（仅异常、助手非流式非错误且有内容、`canEdit` 可见）→ `OntologyFixAdoptDialog`（修复项可改目标值、查看建议原文、填变更说明 / 审批角色 → 仅保存草稿 / 保存并提交审批 / 丢弃）；`Ontology.vue` 治理抽屉新增「待审批数据修复」「修复草稿」卡片与审批记录区分（标签「数据修复」、展开 `OntologyFixDiff`、通过按钮「通过并应用修复」）。接口测试与 UI 端到端验证见项目记忆 `.workbuddy/memory/2026-12-18.md`。

### 风险库演示数据（`risk_db`，手动配置数据源 / SQL 映射）
脚本 `sql/07_risk_db_demo.sql`，与业务库 `ai_platform` 分离、可重复执行（每次重建表 + 灌数据）。已在本地 MySQL 执行过。
连接：`jdbc:mysql://localhost:3306/risk_db`，只读账号 `risk_ro / Risk@2026`（仅 `SELECT`），或 `root / 123456`。

| 表 / 视图 | 数据量 | 可映射到演示本体（域 `dt-risk`） |
|---|---|---|
| `risk_org` | 9 个组织（集团总部 / 发电部 / 燃料管理部 / 财务部 / 安全监察部 / 信息中心 / 河北发电厂 / 山东发电厂 / 电力交易中心） | 对象类型 组织 `ORG` |
| `risk_point` | 17 条风险点（监控中 15、已关闭 2；高 5 / 中 6 / 低 4） | 对象类型 风险点 `RISK` |
| `risk_control` | 24 条控制措施（执行中 23） | 对象类型 控制措施 `CONTROL` |
| `risk_rule` | 14 条制度（含 1 条已废止） | 对象类型 制度 `RULE` |
| `risk_control_rule` | 28 条措施-制度依据关联 | 关系类型 依据制度 `BASED_ON` |
| `risk_event` | 10 条风险事件台账（含 datetime / decimal，未映射测试） | — |
| `v_risk_control_overview` | 风险-控制措施总览视图 | 验证映射 SQL 可直接查视图 |

推荐映射配置（**先同步实例映射，再同步边映射**；SQL 列别名与 keyCol 对应）：

| 映射 | SQL | keyCol / nameCol / srcKeyCol / dstKeyCol | propsCols |
|---|---|---|---|
| 组织 → ORG | `SELECT org_code, org_name, org_type, duty, leader FROM risk_org WHERE status = 1` | key `org_code`，name `org_name` | `{"组织类型":"org_type","职责":"duty","负责人":"leader"}` |
| 风险点 → RISK | `SELECT risk_code, risk_name, risk_level, risk_category, owner_name, possibility, impact_score FROM risk_point WHERE status = 1` | key `risk_code`，name `risk_name` | `{"等级":"risk_level","类别":"risk_category","责任人":"owner_name","可能性":"possibility","影响程度":"impact_score"}` |
| 控制措施 → CONTROL | `SELECT control_code, control_name, control_type, owner_dept, frequency, effect_eval FROM risk_control WHERE status = 1` | key `control_code`，name `control_name` | `{"类型":"control_type","责任部门":"owner_dept","频次":"frequency","有效性":"effect_eval"}` |
| 制度 → RULE | `SELECT rule_code, rule_name, doc_no, issuer, effective_date, status FROM risk_rule WHERE status <> '已废止'` | key `rule_code`，name `rule_name` | `{"文号":"doc_no","发布部门":"issuer","生效日期":"effective_date","状态":"status"}` |
| 拥有风险 OWNS_RISK | `SELECT org_code AS src_key, risk_code AS dst_key FROM risk_point WHERE status = 1` | src `src_key`，dst `dst_key` | — |
| 应对措施 MITIGATED_BY | `SELECT risk_code AS src_key, control_code AS dst_key FROM risk_control WHERE status = 1` | src `src_key`，dst `dst_key` | — |
| 依据制度 BASED_ON | `SELECT r.control_code AS src_key, r.rule_code AS dst_key FROM risk_control_rule r JOIN risk_control c ON c.control_code = r.control_code AND c.status = 1 JOIN risk_rule x ON x.rule_code = r.rule_code AND x.status <> '已废止'` | src `src_key`，dst `dst_key` | — |

说明：
- 演示域里原有的 15 条手工实例、12 条手工边没有 `external_key` / `mapping_id`，同步 `risk_db` 后会与新同步出的实例并存（名称可能相同）；开启了「清理源端」也不会动它们，想保持图干净可手动删掉旧的手工实例。
- 演练源端清理：同步过一次后执行 `UPDATE risk_point SET status = 0 WHERE risk_code = 'RK-2026-015';`，在对应映射勾选「清理源端」再同步 → 该实例及其关联边被清理（边计入连带删除），其余数据不受影响。

### 合同域演示数据源（contract_db，数据源同步）

演示业务库 `contract_db`（`sql/12_contract_db_demo.sql`）与 `ai_platform` 分离，后端启动自动创建/同步，无需手工配置：

| 表 | 数据量 | 映射对象 / 关系（域 `contract`） |
|---|---|---|
| `contract` | 2 条合同 | 对象类型 合同 `CONTRACT` |
| `party` | 3 个相对方 | 对象类型 相对方 `PARTY` |
| `bid_project` | 2 个招标项目 | 对象类型 招标项目 `PROJECT` |
| `contract_clause` | 3 条条款（含结构化数值字段 `prepay_ratio` / `warranty_months` / `penalty_daily_rate`；同时提供 CONTAINS 边） | 对象类型 条款 `CLAUSE` |
| `policy` | 2 条制度 | 对象类型 制度 `POLICY` |
| `contract_party` / `party_project` / `contract_project` | 2 / 3 / 2 条 | 关系 签约方 `SIGNED_WITH` / 参与投标 `BID_FOR` / 对应项目 `FROM_PROJECT`（包含条款 `CONTAINS` 来自 `contract_clause`） |

映射在启动时按名称幂等写入，实例/边按业务主键（合同编号、相对方编码 `P001~P003`、招标编号、条款编码、制度编码）同步；改完 `contract_db` 后在页面点「同步」即可，效果等同于风险域演练。演示库不包含异常表（`contract_anomaly` / `clause_anomaly` / `party_anomaly` / `anomaly_policy` 均已移除），异常只由下列规则生成。

**合同域内置指标规则**（首次启动本域无规则时写入，可在「指标规则」抽屉改阈值/增删；检测生成 3 条异常 + 3 条 HIT_ANOMALY + 3 条 VIOLATES，最终 15 实例 / 16 边）：

| 规则编码 | 规则 | 判定条件 | 严重程度 | 依据制度 | 命中 |
|---|---|---|---|---|---|
| `R-CONTRACT-001` | 预付款比例过高 | 条款 `预付款比例(%)` > 30 | 高 | `PO-001` 合同管理办法 | 预付款条款 40% |
| `R-CONTRACT-002` | 质保期不足 | 条款 `质保期(月)` < 24 | 中 | `PO-001` 合同管理办法 | 质保条款 12 个月 |
| `R-CONTRACT-003` | 违约金比例偏高 | 条款 `违约金日比例(%)` > 0.05 | 中 | `PO-001` 合同管理办法 | 违约金条款 0.1% |

异常全部由本系统指标规则生成：外部同步 12 个实例 / 10 条边 + 规则生成 3 个异常实例 / 6 条边（3 HIT_ANOMALY + 3 VIOLATES）。跨实例类检查（如围标串标：联系人/电话相同）暂不在第一期规则范围内，演示中不预置该异常，可由智能体结合知识库制度与相对方数据提示，后续再扩展重复值规则。

### 知识库（M1）
| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET/POST | `/api/knowledge/bases` | `knowledge:view` / `knowledge:edit` | 知识库列表（按数据范围过滤）/ 新建（编码唯一，可指定所属组织） |
| PUT/DELETE | `/api/knowledge/bases/{id}` | `knowledge:edit` | 改名称描述状态 / 删（库下还有文档则拒绝） |
| GET | `/api/knowledge/bases/{kbId}/documents` | `knowledge:view` | 文档列表（不带 raw_text 大字段；含 `storageKey` / `fileHash`，未保存源文件时两字段为空不返回） |
| POST | `/api/knowledge/bases/{kbId}/documents` | `knowledge:edit` | 上传文档（multipart，字段 `file`，≤10MB，docx/pdf/txt/md）→ 解析 → 切片落库 → 原始文件存 MinIO（`storageKey` / `fileHash`）；MinIO 不可用时降级仅存解析文本与切片，响应无 `storageKey` |
| DELETE | `/api/knowledge/documents/{docId}` | `knowledge:edit` | 删文档及其切片，并尽力删除 MinIO 源文件对象（失败只记日志） |
| GET | `/api/knowledge/documents/{docId}/chunks` | `knowledge:view` | 切片明细（seq / section / chunkType / content / charCount） |
| GET | `/api/knowledge/documents/{docId}/download` | `knowledge:view` | 下载源文件原件：校验知识库可见性后从 MinIO 读取，`Content-Disposition: attachment` 保持原文件名（UTF-8 编码）返回原始字节；历史文档 / 上传时存储失败返回 400 说明；未启用存储返回 400 |
| POST | `/api/knowledge/search` | `knowledge:view` | 检索测试 `{kbId, query, topK, bm25Weight?, vectorWeight?, candidates?, vector?, rewrite?, rerank?}`（后 6 项为调试参数，只对本次请求生效）→ `{mode, vectorModel, vectorNote, rerank, rerankModel, rerankNote, rewrite, rewriteModel, rewriteNote, rewrittenQueries, debug:{params, stages:[{name,label,ok,ms,detail}], totalMs}, hits:[...]}`：`rewrite=true` 表示已用默认对话模型生成额外检索词（`rewrittenQueries`，不含原问题；`rewriteModel` 为模型配置名），未配置模型 / 超时 / 输出不可用时 `rewrite=false` 并写 `rewriteNote`；`hits` 字段 `{chunkId, docId, docName, seq, section, chunkType, content, score, fusedScore, rerankScore, bm25Score, vectorScore, matchType}`：`mode=hybrid`（BM25 + 向量融合，向量服务启用且有向量时）或 `bm25`（未启用 / 库内尚无向量 / 向量服务不可用，`vectorNote` 说明原因与恢复办法）；未重排时 `score` 为融合分（或 BM25 原始分），启用重排时 `score = rerankScore`（0~1 相关度）、`fusedScore` 为重排前融合分；`rerank=true` 表示已重排，重排服务不可用时 `rerank=false` 并回退原排序、`rerankNote` 给出原因；`bm25Score` 归一化前的原始 BM25 分、`vectorScore` 为余弦，`matchType=BOTH|BM25|VECTOR` |
| GET | `/api/knowledge/search/config` | `knowledge:view` | 检索调试面板默认值 `{bm25Weight, vectorWeight, candidateLimit, vectorEnabled, vectorModel, rewriteEnabled, rerankEnabled, rerankModel}` |
| POST | `/api/knowledge/bases/{kbId}/vectors/rebuild` | `knowledge:edit` | 为当前知识库全部切片重新生成向量（切换 embedding 模型或补齐历史数据时用）→ `{kbId, chunks, model}` |
| GET | `/api/knowledge/vectors/status` | `knowledge:view` | 向量 / 重排 / 改写状态 `{enabled, model, missingChunks, rerankEnabled, rerankModel, rewriteEnabled}`（`missingChunks` 为当前模型下尚无向量的切片数） |
| GET | `/api/knowledge/qa-models` | `knowledge:view` | RAG 问答可选模型：只返回启用且有 Key 的配置 `[{id, name, model, provider, isDefault}]`（不暴露 Key，供无 `system:ai` 权限的普通用户选择模型） |
| POST | `/api/knowledge/qa` | `knowledge:view` | RAG 问答 `{kbId, query, topK, modelId?}` → `{answer, model, modelName, promptTokens, completionTokens, references:[...], citationCheck, searchMode, vectorModel, vectorNote, rerank, rerankModel, rerankNote, rewrite, rewriteModel, rewriteNote, rewrittenQueries}`：系统提示词按知识库名称动态生成（通用模板，不绑定风险等具体领域）；混合检索召回（默认 4 条，最多 8）→ 拼上下文 → 调对话模型作答并要求按 `[1][2]` 标注引用；`modelId` 可选，指定后必须存在、启用且有 Key，缺省用默认模型；无命中时直接返回提示、不调用模型；`citationCheck` 校验回答里的 `[n]` / `【n】`：`{valid, total, cited, invalid, uncited, warning}`（无效编号 / 完全未标注时给出 `warning`，其余片段标为 `uncited`） |
| POST | `/api/knowledge/qa/stream` | `knowledge:view` | 同上请求体的 SSE 流式问答（`text/event-stream`，180s 超时）：`refs`（引用片段 + `searchMode / vectorModel / vectorNote / rerank / rerankModel / rerankNote / rewrite / rewriteModel / rewriteNote / rewrittenQueries / model / modelName`）→ 多个 `delta`（`{content}` 增量）→ `done`（完整 `QaVO`，含 `citationCheck`）或 `error`（`{msg}`）；无命中时 `refs` + 一次 `delta` 提示 + `done` |

混合检索口径（`KbService.searchDetailed` + `EmbeddingIndexService`）：查询词 = 原问题 + 查询改写结果（见下段），每一路分别做 BM25 与向量召回后按 chunkId 合并（BM25 保留最高原始分、向量保留最高余弦）；BM25 取 `candidateSize` 候选（未启用重排 `min(topK*2, 40)`，启用重排 `min(max(topK*2, 20), 40)`、候选池 `max(topK, app.rerank.candidates)` 默认 12）；向量对库内全部已存向量做余弦相似度（应用层计算，过滤 `minScore`）取 `candidateSize`；两者按 `bm25Weight × BM25归一化分 + vectorWeight × max(0, 余弦)` 融合（默认 0.55 / 0.45，按两者之和归一化；调试参数可单次覆盖），逐条标注 `bm25Score / vectorScore / matchType`，按融合分降序。
重排口径（`RerankClient` + `KbService.rerankAndLimit`）：开启 `app.rerank.enabled` 且候选 ≥2 时，取融合后前 `max(topK, candidates)` 条切片内容（客户端截断 2000 字）POST 到 `app.rerank.base-url`（留空复用 `app.embedding.base-url`，即同一个 8090 容器）的 `/v1/rerank`，模型默认 `bge-reranker-base`（cross-encoder，`query × 切片` 输出 logit 经 sigmoid 得 0~1 相关度），按相关度降序取 `topK`，回填 `rerankScore` 与 `fusedScore` 并将 `score` 设为重排分；重排失败 / 超时（默认 12s）自动回退融合排序并写 `rerankNote`，不阻断检索；BM25-only（向量不可用）路径同样会走重排。配置：`app.rerank`（`RERANK_ENABLED` 默认 true、`RERANK_BASE_URL` 默认空、`RERANK_MODEL` 默认 bge-reranker-base、`RERANK_TIMEOUT_SECONDS` 默认 12、`RERANK_CANDIDATES` 默认 12）。检索、RAG 问答、智能体知识库召回、工作流知识库节点共用该链路；RAG 问答 `refs` / `QaVO` 附带 `rerank / rerankModel / rerankNote`。
查询改写口径（`QueryRewriteService` + `KbService.searchDetailed`）：开启 `app.query-rewrite.enabled` 时，用默认对话模型（`aiModelService.requireDefault()`，`AiClient.chat` 10s 超时、temperature 0.2、max_tokens 160）把原问题改写成 1~2 条检索友好查询；提示词要求保留原意、补全规范术语 / 同义词、无法确定的指代不猜测替换、去口语词、每行一条；输出按行清洗编号 / 引号 / 前缀，过滤与原问题重复或过短的行，截断 `max-chars`；原问题始终保留并一起参与召回，合并后再走融合与重排（重排仍用原问题）。未配置模型 / 调用超时 / 报错 / 无有效输出时 `rewrite=false`，`rewriteNote` 写原因，检索按原问题继续；追踪新增 `QUERY_REWRITE` span（记录模型、改写词、耗时、token，token 计入 trace 总用量）与 `KB_SEARCH` detail 的 `rewrite / rewrittenQueries`。配置：`app.query-rewrite`（`QUERY_REWRITE_ENABLED` 默认 true、`QUERY_REWRITE_TIMEOUT_SECONDS` 默认 10、`QUERY_REWRITE_MAX_QUERIES` 默认 2、`QUERY_REWRITE_MAX_CHARS` 默认 80）；检索测试 / RAG 问答 / 智能体知识库召回 / 工作流知识库节点共用，响应附带 `rewrite / rewriteModel / rewriteNote / rewrittenQueries`。仅单轮改写，不做多轮指代消解；每次检索多 1 次模型调用。向量服务不可用 / 未启用 / 尚无向量时自动回退 BM25 并在 `mode`、`vectorNote` 中说明，不影响对话与上传。上传文档落切片后自动生成向量；后端启动时后台线程对缺失向量的切片自动补齐（日志 `embedding backfill start/done`）；`kb_chunk` 向量列由 `sql/16_kb_embedding.sql`（及启动自动补列）维护：`embedding LONGBLOB`（float32 小端数组）、`embedding_model VARCHAR(64)`、`embedding_dim INT`。

检索调试面板口径（`SearchProperties` / `SearchDebugVO` / `KbService`）：配置 `app.search`（`SEARCH_BM25_WEIGHT` 默认 0.55、`SEARCH_VECTOR_WEIGHT` 默认 0.45、`SEARCH_CANDIDATE_LIMIT` 默认 40）给出全局默认值；`SearchReq` 的 `bm25Weight / vectorWeight / candidates / vector / rewrite / rerank` 可对单次请求覆盖（权重按和归一化、非法值回退默认，候选上限 clamp 5~40，布尔留空用全局开关），不改变全局配置，也不影响 RAG 问答 / 智能体 / 工作流的默认检索。`/api/knowledge/search` 返回 `debug`：`params` 为本次生效参数，`stages` 依次记录 `prepare / rewrite / bm25 / vector / fusion / rerank / final`（每项 `{name,label,ok,ms,detail}`，`ok=false` 表示关闭或降级，detail 含各路命中数、查询词、权重、重排候选数、note 等），`totalMs` 为总耗时。知识库页「调试面板」按钮展开后可改参数并「用当前参数重新检索」，结果区显示七阶段耗时与明细；「恢复默认」还原到 `/search/config` 的全局值。
切片口径：结构感知（`StructureChunker`）——标题只作为章节路径 `section`，正文按段落累积到 500 字上限、优先在段落/句子边界切；表格整体成块（上限 1200 字），超长表格按行拆且每片重复表头。表格统一存 markdown。
检索口径：混合检索 = 应用层 BM25（k1=1.5, b=0.75；中文按 bigram 分词、英文数字按词切（无词典依赖）；`section` 命中按 2 倍词频加权；`Bm25Lexicon` 提供内置中英文停用词（查询侧与文档侧都过滤）和领域同义词（查询侧扩展：`风控=风险控制=风险管控`、`内控=内部控制`、`风险评估=风险评价`），可通过 `app.knowledge.bm25.extra-stopwords` / `extra-synonyms` 扩展（同义词格式 `A=B=C;D=E`））+ 向量召回（本地 Docker `bge-small-zh-v1.5` 512 维，切片内容截断 4000 字向量化后存 `kb_chunk.embedding`；查询向量化后对库内向量做余弦相似度），两路按 `0.55 / 0.45` 加权融合并回填 `matchType`；向量服务不可用时自动退化为 BM25。嵌入式向量存 MySQL BLOB、余弦在应用层计算（无独立向量库），适合演示与万级切片以内规模，更大规模需换向量数据库 / ANN 索引。
RAG 引用校验（`CitationChecker`）：回答中 `[n]`/`【n】` 与 `references` 逐一核对，返回 `cited` / `invalid` / `uncited`；无效编号或完全没有引用时 `warning` 提示；知识库页把引用标成可点击胶囊（点击定位并高亮对应片段），无效编号标红划线，引用片段标「已引用 / 未引用」。

**源文件存储（MinIO）**：上传原始文件存私有 bucket（默认 `ai-platform`，key `kb/{kbId}/{yyyyMM}/{uuid}.{ext}`，`kb_document.storage_key` 记录、`file_hash` 记 SHA-256），解析文本 / 切片仍进 MySQL（`raw_text` 超 500,000 字符截断，原件不截断）。知识库文档列表操作列「下载」仅在 `storageKey` 非空时显示（历史文档无原件，接口返回明确 400 提示）；浏览器不直连 MinIO，下载走后端鉴权 + 数据范围校验。前端下载用 blob + `a.download`，blob URL 延迟 60s 释放（过早 revoke 会打断下载）。配置 `app.storage.*`（`STORAGE_ENABLED` / `MINIO_ENDPOINT` / `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` / `MINIO_BUCKET` / `MINIO_CONSOLE_URL`，默认 `http://localhost:9000`、`aiplatform` / `AiPlatform@2026`、`ai-platform`，连接/读写超时 15s）；MinIO 不可用时上传不阻断（记 WARN 日志、响应无 `storageKey`、页面黄色提示）。本地容器：`docker run -d --name ai-platform-minio --restart unless-stopped -p 9000:9000 -p 9001:9001 -e MINIO_ROOT_USER=aiplatform -e MINIO_ROOT_PASSWORD=AiPlatform@2026 -v E:/docker/minio/data:/bitnami/minio/data ai-platform-minio:local`（本机镜像由 `bitnamilegacy/minio:latest` 重 tag，控制台 http://localhost:9001）。DDL：`sql/23_kb_source_file.sql`（启动也会自动补列）。

### 对话模型配置（系统管理 → 模型配置）
| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/ai/models` | `system:ai` | 配置列表（API Key 只返回脱敏 `apiKeyMask` + `hasKey`，不返回明文） |
| POST | `/api/ai/models` | `system:ai` | 新增配置 `{name, provider, baseUrl, model, apiKey, temperature, maxTokens, isDefault, status}`；第一条自动默认 |
| PUT | `/api/ai/models/{id}` | `system:ai` | 修改配置；`apiKey` 留空沿用已保存的 Key；默认项不能直接取消，改默认请切换另一条 |
| DELETE | `/api/ai/models/{id}` | `system:ai` | 删除配置；若删掉默认且有其它启用项会自动补一个默认 |
| POST | `/api/ai/models/{id}/default` | `system:ai` | 设为默认模型（并启用），RAG 问答使用默认模型 |
| POST | `/api/ai/models/test` | `system:ai` | 测试连接 `{id?, baseUrl?, model?, apiKey?}`：`apiKey` 留空且带 `id` 时用库里的 Key；发一条 `ping` 验证地址/Key/模型名，返回 `{ok, latencyMs, reply, model}` 或 `{ok:false, error}` |

模型调用走 OpenAI 兼容的 `POST {baseUrl}/chat/completions`（`AiClient`：非流式 + SSE 流式，超时 90s，固定 HTTP/1.1 以兼容对 h2c 升级请求会丢失 body 的自建网关）；`baseUrl` 末尾带不带 `/v1`、`/chat/completions` 均可，自动规范化；测试连接发 `ping`（max_tokens 64，兼容先输出思考内容的推理模型，如 Qwen3 系列）；推理模型建议在模型配置里把 `max_tokens` 调大（如 4096），避免思考内容占满额度导致正文为空。
API Key 落库在 `ai_model.api_key`（仅后端可读，页面只显示 `sk-3****ff31` 这类脱敏值）；首次启动若 `ai_model` 为空且 yml 的 `app.ai.api-key` / `chat-model` 有值，会自动写入一条默认配置作为种子；也可直接在页面新增。**DeepSeek 只有 chat 接口（无 embedding）；向量召回由本地 Docker 向量服务 `embedding-service`（`bge-small-zh-v1.5`，512 维，OpenAI 兼容 `/v1/embeddings`）提供，配置在 `app.embedding.*`，不依赖对话模型供应商；rerank 走同容器 `/v1/rerank`，查询改写复用默认对话模型。** 对话模型调用支持非流式（`AiClient.chat`）与 SSE 流式（`AiClient.chatStream`，请求带 `stream=true` + `stream_options.include_usage=true`，按 `delta.content` 增量回调、`delta.tool_calls` 按 index 合并成完整工具调用，流式下 `tool_calls` 汇聚完整后才执行工具）。

### 智能体（M2）
| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/agents` | `agent:view` | 智能体列表（按数据范围过滤，创建人始终可见），带组织、模型、绑定知识库名、本体域 `domainIds / domainNames`（兼容字段 `domainId / domainName` 分别为首个域 / 用「、」拼接的名称） |
| GET | `/api/agents/options` | `agent:view` | 配置页选项 `{models, kbs, domains, tools}`（启用模型 / 当前用户可见知识库 / 本体域 / 启用且可见的工具） |
| POST/PUT/DELETE | `/api/agents`、`/api/agents/{id}` | `agent:edit` | 新建 / 编辑 / 删除：`{name, orgId, description, systemPrompt, modelId, kbIds, domainIds, toolIds, toolMode, topK, ontTopK, status}`；同组织名称唯一；`domainIds` 可绑定多个本体域（最多 5 个，缺省为空不绑定；未传 `domainIds` 时兼容旧的单个 `domainId`）；`modelId / kbIds / domainIds / toolIds` 可空（工具需存在、启用且有权限绑定）；`toolMode` 为工具调用方式：`AUTO`（默认，模型自动）/ `MANUAL`（人工引用）；删除智能体级联删除其会话、消息与工具调用日志 |
| POST | `/api/agents/chat` | `agent:view` | 对话 `{agentId, conversationId?, question, toolIds?, seed?, seeds?}` → `{conversationId, answer, model, modelName, promptTokens, completionTokens, domainId, domainName, kbHits, ontInstances, ontEdges, toolCalls}`（多域绑定时 `domainName` 用「、」拼接；`ontInstances[]` 带所属 `domainName` 便于区分来源）；`toolCalls` 为本轮工具调用记录（`toolId/toolCode/toolName/args/result/status/errorMsg/durationMs/triggerSource`）；`toolIds` 仅 `toolMode=MANUAL` 时生效，为人工引用的工具（须绑定当前智能体且启用）；`conversationId` 为空新建会话，否则在当前会话续聊（校验归属）；`seed` 可选 `{domainId, instanceId, scene}`：以图谱种子实例做确定性邻域召回（见下文编排第 3 点），传入 `instanceId` 时忽略关键词召回，`domainId` 缺省取绑定域首个，非绑定域 / 实例不存在返回 400；`seeds` 为 `seed` 数组，批量解读一次最多 20 个（优先于 `seed`，所有种子必选、合并邻域，追踪 `mode=SEEDS`） |
| POST | `/api/agents/chat/stream` | `agent:view` | 同上请求体的 SSE 流式对话（`text/event-stream`，180s 超时，服务端 `streamExecutor` 线程池 + 继承登录用户上下文）：`meta`（`{conversationId}` 提前建立/复用会话）→ 多个 `status`（`{text}` 过程提示：正在检索知识库与本体… / 正在生成回答… / 正在思考并调用工具… / 正在调用工具：xxx…）→ 多个 `delta`（`{content}` 文字增量；无命中不调模型时一次推送提示文本）→ `done`（完整 `ChatVO`，字段同 `/chat`；工作流型智能体为整段一次 `delta`）或 `error`（`{msg}`）；多轮工具调用按轮流式输出并在轮次间推送 `status` |
| GET | `/api/agents/{agentId}/conversations` | `agent:view` | 当前用户在该智能体下的历史会话（按最近更新倒序）；长会话超阈值后返回 `summary`（早前对话压缩摘要，未触发时为空） |
| GET | `/api/agents/conversations/{conversationId}/messages` | `agent:view` | 会话消息（assistant 消息带当时保存的 `kbHits` 引用快照、本体实体/关系快照、`toolCalls` 工具调用快照、模型与 token 统计；user 消息带 `toolRefIds / toolRefNames` 人工引用工具；只能读自己的会话） |
| DELETE | `/api/agents/conversations/{conversationId}` | `agent:view` | 删除自己的会话及消息 |

对话编排（`AgentChatService`）：
1. 保存本轮提问；组装历史上下文（见下方「长对话摘要」）：未超阈值取最近 6 条历史消息（3 轮），超阈值则取「摘要 + 最近 N 轮」；同时提取最近 2 条用户提问作为本体召回的追问提示 `hint`
2. 知识库召回：逐个绑定库执行 BM25 检索（`topK` 1~8，默认 4），合并按分数取 TopK；库不存在/无权访问跳过
3. 本体召回（`AgentContextService`）：对绑定的每个本体域分别打分合并——域内实体打分（问题含完整实体名 +12；分词命中名称 +3；属性名与值同时出现 +4 等）→ 种子只占约一半预算，优先完整实体名命中（本轮问题，否则用追问提示中的实体名），其余预算沿边 BFS 扩展到相邻实体（如 风险点 → 应对措施 → 依据制度、合同 → 签约方 / 条款 → 异常 → 制度）→ 返回选中实体（`ontTopK` 1~20，默认 8）及两端都在选中集内的关系（每域最多 60 条）；**绑定多个域时按域分配实例预算**（每域至少 1 条，某域不足时剩余预算顺延给后续域），单域行为与原逻辑一致。
   **图谱种子召回（`seed`）**：请求带 `seed.instanceId` 时不走关键词打分，改为 `retrieveBySeed(domainId, instanceId, max(ontTopK, 12))`——从种子实例沿边做无向 BFS（最多 4 跳；同层按 `CLAUSE → POLICY → CONTRACT → PARTY → PROJECT → ANOMALY → 其它` 排序；同一对象类型最多 3 条；`POLICY` 制度节点只作叶子带出、不再从制度扩散，避免把其它合同上违反同一制度的无关异常拉进来）→ 返回实例首条即种子，`OntFacts` 增加 `seedId / seedName / seedTypeName`，用户提示词标注「当前聚焦……（实体列表第一条），以下为其图谱邻域」；种子域未绑定、域不存在、实例不属于该域时抛 400；追踪 span 名为「本体召回 · 图谱种子邻域」，`detail` 记录 `mode=SEED / seedDomainId / seedInstanceId / seedName / scene / instances / edges`。
   **批量种子召回（`seeds`）**：`ChatReq.seeds` 为 `seed` 数组（与 `seed` 二选一、`seeds` 优先，>20 个在调用模型前直接拒绝），`AgentContextService.retrieveBySeeds(domainId, instanceIds, maxInstances)` 把全部种子放进选中集（预算 `min(20, max(ontTopK, 8+2×种子数))` 至少容纳全部种子），再按单种子规则合并邻域；`OntFacts` 增加 `seedIds/seedNames`，提示词要求按「共性判定依据 / 按规则或制度分组 / 涉及合同与相对方 / 处理优先级与建议」组织回答；追踪 span 名「本体召回 · 批量异常邻域」，`detail` 记 `mode=SEEDS / scene=ANOMALY_BATCH`。前端实例表勾选异常后「批量解读异常」抽屉即走该路径（只读，不展示「采纳为修复建议」）
4. 组装提示词：绑定的系统提示词（留空用默认通用智能助手提示词）+ 通用回答规则（仅依据资料、引用标 `[n]`、纯文本）+ 历史上下文（最近 3 轮，或「摘要 + 最近 N 轮」）+ 本轮 `【参考资料】`/`【本体知识】`/`【问题】`；多域绑定时实体行会标注「（域：名称）」
5. 调用智能体绑定模型（留空用默认模型）；绑定了知识库或本体但两边都未命中、且未绑定可用工具时直接返回提示、不调用模型（`model="none"`）
6. **工具调用（M3）**：
   - `AUTO` 自动：把绑定的工具定义转成 OpenAI `tools` + `tool_choice=auto` 下发；模型返回 `tool_calls` 后逐个执行（内置或 HTTP）→ `role=tool` 回填结果 → 再调模型，最多 3 轮/最多 8 次调用；工具失败把失败信息回填给模型，不中断对话；未绑定工具时不传 `tools`
   - `MANUAL` 人工引用：普通对话不传 `tools`（退化为纯知识库/本体问答）；用户点击工具 chips 后 `chat` 带 `toolIds`，仅把所选工具子集暴露给模型（单轮最多 5 个），**只选 1 个时首轮用 `tool_choice` 指定函数名强制调用，执行后关闭工具**让模型基于结果作答；选多个时首轮 `tool_choice=required`、后续仅在所选子集内 `auto`；`triggerSource` 记为 `MANUAL`；引用工具 id 写入 user 消息 `ref_tool_ids`，历史回看可还原；未绑定/已停用工具、非法 `toolMode` 返回 400
7. 回答与引用/本体/工具调用快照落 `agent_message`（`tool_calls_json`），刷新会话更新时间

**长对话摘要（P3）**：`agent_conversation` 加 `summary` / `summary_msg_count` 列（`sql/26_p3_orchestration.sql`，`DataInitializer` 启动幂等补列，无需手动跑 SQL）；配置 `app.agent.conversation-summary`（`CONVERSATION_SUMMARY_ENABLED` 默认 true、`CONVERSATION_SUMMARY_TRIGGER_MESSAGES` 默认 12、`CONVERSATION_SUMMARY_KEEP_ROUNDS` 默认 3、`CONVERSATION_SUMMARY_TIMEOUT_SECONDS` 默认 20、`CONVERSATION_SUMMARY_MAX_CHARS` 默认 600）。会话消息总数超过 `triggerMessages` 时，`AgentChatService.buildHistoryRounds` 把「除最近 `keepRounds` 轮之外的较早消息」交给默认模型增量压缩成摘要（已有摘要作为上下文一起送入，避免每轮重复调模型：仅当 `total - summaryMsgCount >= keep` 时才重新生成），写入 `summary` 与 `summaryMsgCount`；送模型的上下文变为一条 `system` 摘要消息 + 最近 `keepRounds*2` 条消息，历史轮次不再随对话线性增长。摘要模型调用失败 / 超时自动降级为最近 6 条历史，不阻断对话；`ConversationVO.summary` 供会话列表展示（前端下拉项显示摘要片段）。验收：阈值调小到第 3 轮触发摘要、摘要保留首轮代号、第 5 轮模型凭摘要答出首轮事实、`promptTokens` 由 202→219→272→304→314 平稳（未线性膨胀）。

首次启动若 `agent` 表为空，自动写入演示智能体「风险管理助手」（集团总部，绑定知识库「风险管理制度库（演示）」与本体域「企业风险管理」，`topK=4, ontTopK=8`）。首次建工具（`tool_def` 为空）时会写入内置工具并给该演示智能体绑定，便于开箱体验。启动时还会幂等补齐演示智能体「合同审查助手」（集团总部，绑定合同制度库、本体域「合同管理」、内置工具，工具模式 AUTO，`topK=4, ontTopK=12`），以及只读智能体「异常解读助手」（集团总部，仅绑定本体域「合同管理」，不绑知识库与工具，`ontTopK=14`；专用提示词按「异常结论 → 判定依据 → 影响范围 → 可能原因与处理建议」解读，对应图谱详情面板的「让智能体解读这条异常 / 问智能体」入口）。

### 工具（M3）

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/tools` | `tool:view` | 工具列表（全局内置工具对所有角色可见；HTTP 工具按 `org_id` 数据范围过滤，创建人始终可见） |
| POST/PUT/DELETE | `/api/tools`、`/api/tools/{id}` | `tool:edit` | 新建 / 编辑 / 删除工具：HTTP 类型 `{orgId, code, name, description, type:"HTTP", url, method, headers:[{name,value}], params:[...], status}`；**智能体类型** `{orgId, code, name, description, type:"AGENT", agentId, params:[...], status}`（把目标智能体封装成可调用工具，`agentId` 存 `config_json`，VO 回 `agentId/agentName`）；请求头值一律 AES-256-GCM 加密存库（`enc:v1:` 前缀），VO 只返回 `value:""` + `hasValue` + `maskedValue`；编辑时同名请求头 `value` 留空表示保持原值（历史明文会在保存时就地加密）；内置工具仅允许改名称 / 说明 / 状态，不可删除；删除工具自动解除智能体绑定；`type` 不支持 `MCP`（由 MCP 服务同步生成） |
| POST | `/api/tools/{id}/test` | `tool:edit` | 页面测试调用 `{args:{...}}` → `{status, result, errorMsg, durationMs, triggerSource:"TEST", ...}`；同时写入调用日志（`triggerSource=TEST`） |
| GET | `/api/tools/logs` | `tool:view` | 调用日志（`?toolId=&limit=`，默认最近 100 条、最多 200；含智能体名、调用人、状态、耗时、触发来源 `triggerSource`（`AUTO` 模型自动 / `MANUAL` 人工引用 / `TEST` 页面测试）、入参与结果） |

工具类型：
- **BUILTIN 内置**（`org_id=0` 全局，系统启动时幂等写入）：
  - `kb_search(query, topK?)`：检索绑定知识库（未绑定则查当前用户可见库）并返回文档名 / 章节 / 原文片段
  - `ont_search(keyword, domainId?, domainIds?, limit?)`：按关键词检索本体实体（名称 / 属性 / 类型名命中）并沿边扩展一跳，返回实体属性与关系；智能体绑定了多个本体域时逐个检索并按域分配 `limit` 预算（结果分「【域名称】」段），未绑定智能体时用参数 `domainId` 或 `domainIds`（数组或逗号分隔）
- **AGENT 智能体工具（P3）**：`type=AGENT`，绑定 `agentId`；执行时用 `question`（来自参数定义，缺省取拼装的问题）作为提问调 `AgentChatService.chat(目标智能体)`，把回答作为工具结果返回，走与 HTTP 工具相同的 `executeForChat` 路径，因此 `ChatVO.toolCalls` / `agent_message.tool_calls_json` 会记录完整调用明细（工具名 / 入参 / 结果 / 状态 / 耗时 / 触发来源）。**防递归**：`ToolService` 用 `ThreadLocal` 调用栈记录已在链中的智能体 id，重复出现或超过 `MAX_AGENT_TOOL_DEPTH`（3 层）直接拒绝；`AgentChatService → ToolService → AgentChatService` 的循环依赖用 `@Lazy` 字段注入打破。前端工具页新建弹窗可选「HTTP 接口 / 智能体」，选智能体后显示目标智能体下拉（`/api/agents`）与 `question` 参数说明，列表「配置」列显示目标智能体名，统计 chip 单列「智能体工具」数。
- **HTTP 接口**（页面配置）：仅允许 `http/https`；请求地址与请求头值支持 `{{参数名}}` 占位（自动 URL 编码/替换）；GET / DELETE 的其余参数拼查询串，POST / PUT / PATCH 作为 JSON 请求体；不跟随重定向，连接 5s / 请求 8s 超时，响应最多读 64KB、返回结果截断到 4000 字；非 2xx 视为失败并记录错误摘要；调用日志记录入参、结果 / 错误与耗时
- **HTTP 请求头加密**：所有请求头值用 `DsCrypto`（AES-256-GCM，密钥 `app.ont-sync.secret` / `ONT_SYNC_SECRET`）加密后存 `tool_def.config_json`（格式 `enc:v1:<base64>`）；接口与编辑页不回显明文；运行时解密后再做 `{{参数}}` 替换；历史明文请求头仍可执行，并在下次保存 / 编辑时自动加密（密文值编辑留空保持旧值；改请求头名称需重新填写）
- **SSRF 出网防护（`ToolHttpGuard`）**：默认 `app.tool.http.block-private=true`——保存配置时拦截 localhost / 内网字面量 IP（10/8、172.16/12、192.168/16、127/8、169.254/16、0.0.0.0/8、100.64/10、IPv6 回环 / ULA / IPv4-mapped 等）以及主机名占位符；**请求前解析 DNS 并逐个地址校验**，拦截域名解析到内网 / 回环 / 链路本地 / 保留地址（防 `127.0.0.1.nip.io` 类绕过；不跟随重定向已由 HttpClient 保证）。`app.tool.http.allowed-hosts`（`TOOL_HTTP_ALLOWED_HOSTS`，逗号分隔，支持精确主机、`*.example.com`、`.example.com`）非空时只允许白名单主机，**白名单主机视为显式信任、可访问内网 / 本机地址**（用于企业内网接口或联调）。域名 DNS 校验与建连之间存在 DNS Rebinding 理论窗口，未做连接 IP 固定

校验：编码 `字母开头 + 字母数字下划线`（2~40，全局唯一，作为模型 function name）；说明必填（≤500，模型据此判断是否调用）；参数名合法且不重复（≤20 个），类型限 `string / integer / number / boolean`；请求头 ≤20 个且名称合法、值不含换行（≤2000 字符）。
工具权限：`tool:view` / `tool:edit` 授予 `ADMIN / MODELER / ORG_ADMIN`；`VIEWER` 默认无工具页权限（需要时可在角色权限里勾选）。

### MCP 服务（P0，Streamable HTTP 客户端）

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/mcp/servers` | `tool:view` | MCP 服务列表（按 `org_id` 数据范围过滤，创建人始终可见；含 `transport`、`authType`、`hasToken`、掩码后的 `headers`、`toolCount`、`lastSyncAt`、`lastError`，不返回密文） |
| POST / PUT / DELETE | `/api/mcp/servers`、`/api/mcp/servers/{id}` | `tool:mcp` | 新建 / 编辑 / 删除 MCP 服务：`{orgId, name, endpoint, transport:"HTTP", authType:"NONE"|"BEARER"|"HEADER", token, headers:[{name,value}], status}`；认证令牌或请求头 JSON 以 AES-256-GCM 密文（`enc:v1:`）存 `mcp_server.auth_enc`，编辑时 `token` 留空 / 同名请求头 `value` 留空表示保持原值；删除服务联动删除其同步生成的 `tool_def` 并解除智能体绑定 |
| POST | `/api/mcp/servers/test` | `tool:mcp` | 草稿测试连接（`McpServerReq`，带 `id` 时复用已保存的认证）：`initialize` 握手 → 返回 `{ok, serverName, protocolVersion, toolCount, durationMs, message}` |
| POST | `/api/mcp/servers/{id}/test` | `tool:mcp` | 已保存服务测试连接，同上 |
| POST | `/api/mcp/servers/{id}/sync` | `tool:mcp` | 拉取 `tools/list`（支持 `cursor` 分页，最多 10 页 / 200 工具）并同步为 `tool_def` 中 `type=MCP` 的工具：新增 / 更新（`schema` 变更即更新）/ 恢复重新出现的停用工具 / 停用远端已消失的工具，返回 `{total, created, updated, disabled, tools[]}`；失败记录 `last_error` 后原样抛出，不破坏已有工具 |

要点：
- **协议**：仅支持 MCP Streamable HTTP（`POST` JSON-RPC 2.0：`initialize` → `notifications/initialized` → `tools/list` → `tools/call`；协议版本 `2025-03-26`；响应兼容 `application/json` 与 `text/event-stream`，SSE 取 `id` 匹配的 `data:` 事件；自动回带 `Mcp-Session-Id` 与 `MCP-Protocol-Version`；连接 5s / 请求 15s 超时，响应上限 4MB）。**不支持 stdio 与旧版 HTTP+SSE**。
- **安全**：端点 URL 保存与调用前都走 `ToolHttpGuard`（静态校验 + DNS 校验，不跟随重定向）；本机 / 内网 MCP 服务需配置 `app.tool.http.allowed-hosts`（`TOOL_HTTP_ALLOWED_HOSTS`，逗号分隔，支持 `*.example.com` / `.example.com`）；`Authorization` / `Content-Type` / `Accept` / `Mcp-Session-Id` 等协议头保留，不允许用户自定义覆盖。
- **工具形态**：`tool_def.type=MCP`，`server_id` / `remote_name` 关联来源服务，`config_json = {serverId, remoteName, inputSchema}`（保留远端原始 JSON Schema）；页面新建 / 编辑 MCP 工具只允许改名称 / 说明 / 状态，编码与参数只读，不能手工新建 MCP 工具。
- **调用**：`ToolService.executeMcp` 每次调用新建会话并 `tools/call`；`isError=true` 透传为失败；工作流入参强制转字符串，调用前按原始 `inputSchema` 把 `integer/number/boolean/array/object` 字符串纠正为对应类型；智能体 function calling 直接使用原始 `inputSchema` 作为 `parameters`（保留数组 / 对象 / 枚举）。
- **权限**：只读用 `tool:view`，写操作（新建 / 编辑 / 删除 / 测试 / 同步）需 `tool:mcp`；`tool:mcp` 启动时自动授予 `ADMIN / MODELER / ORG_ADMIN`，`VIEWER` 默认无。
- **前端**：「工具」页签分为「工具列表」与「MCP 服务」两个页签；MCP 工具行显示 `MCP` 标签与「服务名 · remoteName」；服务页签支持测试连接 / 同步工具 / 编辑 / 删除（按 `tool:mcp` 控制写按钮，无 `tool:edit` 时测试 / 编辑 / 删除均隐藏）。

### 演示数据：工具 / MCP / 效果评测（启动幂等补齐）

后端启动时在 `DataInitializer` 中按编码 / 名称 / 空表判断幂等补齐，已存在则跳过（不覆盖用户改动）：

| 类别 | 演示数据 | 说明 |
|---|---|---|
| 工具（M3） | `kb_search` 知识库检索、`ont_search` 本体数据检索（BUILTIN，原有） | 首次启动 `tool_def` 为空时写入 |
| 工具（P3） | `contract_review_agent` 合同审查助手、`risk_qa_agent` 风险管理助手（AGENT） | 按编码补齐，`config_json={"agentId":N}`，目标智能体不存在时跳过；参数 `question` |
| 工具（HTTP） | `platform_health` 平台健康检查（HTTP） | `GET http://127.0.0.1:${server.port}/api/system/health`，用于演示 HTTP 工具配置与测试；内网 / 本机地址需在 `app.tool.http.allowed-hosts`（环境变量 `APP_TOOL_HTTP_ALLOWED_HOSTS`）中放行 |
| MCP 服务（P0） | 「风险计算演示 MCP」`http://127.0.0.1:18090/mcp`（认证 NONE）+ 同步 3 个工具：`risk_matrix_level` 风险矩阵定级、`calc_expression` 四则运算、`date_diff` 日期天数差 | 仅当 `mcp_server` 为空且配置了 `app.mcp.demo-endpoint`（环境变量 `APP_MCP_DEMO_ENDPOINT`）时创建并立即调用 `McpServerService.sync` 同步；连接 / 同步失败自动回滚删除记录 |
| 效果评测（M5） | 3 个评测集：`风险管理制度问答评测（演示）`（QA，4 条）、`合同审查制度问答评测（演示）`（QA，4 条）、`智能体效果评测（演示）`（AGENT → 风险管理助手，2 条） | 仅当 `eval_dataset` 为空时写入；参考答案 / 关键词取自演示文档原文，期望切片按知识库切片序号（`seq`）解析成实际 `kb_chunk.id`；含期望切片与关键词，可直接运行评测 |

**演示 MCP 服务**（`mcp-demo/server.mjs`，Node 20 零依赖）：
- 端点：`POST /mcp`（Streamable HTTP，JSON-RPC 2.0：`initialize` → `notifications/initialized`（202）→ `tools/list` → `tools/call`），健康检查 `GET /health`（返回 `{status, server, version, tools}`）；默认端口 18090（`PORT` 覆盖）。
- 工具：`risk_matrix_level(probability 1~5, impact 1~5)` 按 分值=可能性×影响程度 输出等级（≥20 重大 / ≥12 较大 / ≥6 一般 / <6 低）与建议；`calc_expression(expression)` 支持 `+ - * /`、括号与小数（递归下降解析，无 `eval`，除零报错）；`date_diff(start_date, end_date)` 按 `YYYY-MM-DD` 返回带符号天数差。参数非法 / 除零返回 `isError:true`。
- 线上部署方式：镜像复用本地 `docker.m.daocloud.io/library/node:20-bookworm-slim`，挂载脚本只读运行，仅绑定宿主机 `127.0.0.1:18090`（不对外暴露），compose 服务：
  ```yaml
  ai-platform-mcp-demo:
    image: docker.m.daocloud.io/library/node:20-bookworm-slim
    container_name: ai-platform-mcp-demo
    restart: unless-stopped
    command: ["node", "/app/server.mjs"]
    environment:
      PORT: "18090"
    ports:
      - "127.0.0.1:18090:18090"
    volumes:
      - /data/ai-platform/mcp-demo/server.mjs:/app/server.mjs:ro
    networks:
      - ai-platform-net
  ```
  并在后端环境变量配置 `APP_TOOL_HTTP_ALLOWED_HOSTS=127.0.0.1` 与 `APP_MCP_DEMO_ENDPOINT=http://127.0.0.1:18090/mcp`（白名单模式下 HTTP 工具与 MCP 服务仅允许访问 `127.0.0.1`；如需访问其它主机，把主机加入白名单）。



### 工作流（M4，DAG 画布编排）

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/workflows` | `workflow:view` | 工作流列表（按 `org_id` 数据范围过滤，创建人始终可见；含状态、节点/连线数、是否已生成 API Key） |
| GET | `/api/workflows/options` | `workflow:view` | 画布配置下拉数据：可用对话模型（启用且有 Key）、可见知识库、本体域、启用工具（含参数定义） |
| GET | `/api/workflows/{id}` | `workflow:view` | 工作流详情（含 `graphJson`、`status`、`apiKey`、`createdByName`） |
| POST / PUT | `/api/workflows`、`/api/workflows/{id}` | `workflow:edit` | 新建 / 编辑：`{orgId, code, name, description, graphJson}`；`code` 留空自动生成 `wf_` + 10 位，填写需 `^[A-Za-z][A-Za-z0-9_]{1,39}$` 且全局唯一；保存前做图校验（见下） |
| DELETE | `/api/workflows/{id}` | `workflow:edit` | 删除工作流（连同其运行记录） |
| POST | `/api/workflows/{id}/run` | `workflow:view` | 页面试运行：`{question, inputs?}` → `{id, status, outputText, errorMsg, nodeRuns:[{nodeId,type,label,status,summary,outputText,error,durationMs,attempts,children?,iterations?}], durationMs, promptTokens, completionTokens, source:"PAGE"}`；`children` 为容器节点（loop 每轮 / parallel 每分支，`type=iteration|branch`）的子明细树、`iterations` 为循环实际轮数；节点级失败返回 200 + `status:"ERROR"`（`errorMsg` 形如「节点「名称」：原因」，容器失败时 `children` 仍保留已执行轮次/分支）；工作流已停用（status=2）返回 400 |
| GET | `/api/workflows/{id}/runs?limit=` | `workflow:view` | 运行记录（默认 50、最多 100，按时间倒序） |
| GET | `/api/workflows/runs/{runId}` | `workflow:view` | 单次运行详情（输出、节点明细、错误、tokens、来源 `PAGE` / `API` / `AGENT`） |
| POST | `/api/workflows/{id}/publish` | `workflow:edit` | 发布：校验图、置 `status=1`，首次生成 `api_key`（`wf_` + UUID hex），重复发布保留原 Key |
| POST | `/api/workflows/{id}/unpublish` | `workflow:edit` | 停用：`status=2`（页面与开放 API 均不可再运行，保留 Key 便于重新发布） |
| POST | `/api/workflows/{id}/reset-key` | `workflow:edit` | 重置 API Key（旧 Key 立即失效） |
| POST | `/api/open/workflows/{code}/run` | 免登录，请求头 `X-API-Key` | 开放 API：校验工作流存在、`status=1`、Key 一致后以创建人身份执行；请求体 `{question, inputs?}`，成功与页面试运行同结构（`source:"API"`）；Key 缺失/错误/未发布/停用均返回 400 |

**图模型 `graph_json`**：`{"nodes":[{"id","type","label","x","y","config":{}}],"edges":[{"id","source","target","sourceHandle","targetHandle"}]}`。
- 节点类型：`start` 开始（id 固定 `start`，输出 `question` / `input`）· `kb` 知识库检索 · `ont` 本体检索 · `tool` 工具调用 · `llm` 大模型 · `condition` 条件分支（出边必须带 `sourceHandle=true|false`）· `approval` 人工审批 · `loop` 循环容器 · `parallel` 并行容器 · `output` 输出。节点 id 字母开头 + 字母数字下划线（≤40），由前端自动生成（`kb_1`、`llm_2` 等）；最多 60 节点 / 120 连线（含容器子流程递归计数）。
- 保存 / 发布 / 运行统一校验：必须有且仅有一个 `start`、至少一个 `output`、不能成环（Kahn 拓扑）、所有节点必须从 `start` 可达、`output` 不能再连出、`start` 不能作为连线终点、条件节点出边必须标明「是 / 否」分支、`kb` 必须选知识库、`ont` 必须选本体域、`tool` 必须选工具。
- 变量模板 `{{节点id.字段}}`：`start.question`、`start.input`、`kb_1.text`、`kb_1.count`、`ont_1.text`、`ont_1.count`、`ont_1.edgeCount`、`tool_1.result`、`llm_1.text`、`cond_1.branch`、`out_1.text`；未解析的变量原样保留并记入该节点 `summary` 的「未解析变量」。

**节点执行口径**：
- `kb`：复用 `KbService.search`，默认 query `{{start.question}}`，`topK` 1~8，输出带「【参考资料】[n]」；无命中不报错（`count=0`）。
- `ont`：复用 `AgentContextService.retrieve(domainIds, query, null, limit)`，最多 5 个域、`limit` 1~20，输出实体与关系。
- `tool`：复用 `ToolService.executeForWorkflow`（日志 `trigger_source=WORKFLOW`，`Tool.vue` 显示「工作流调用」）；按工具参数定义逐个模板渲染并转成 integer/number/boolean；工具返回非 `SUCCESS` 即节点失败。
- `llm`：`modelId` 为空走默认模型；`systemPrompt` 留空用内置；`contextMode=auto` 时自动汇总所有祖先中已成功执行的 `kb/ont/tool` 节点文本 + `userPrompt`（留空取问题）；累加 prompt/completion tokens。
- `condition`：支持 `rules` 数组（最多 10 条）多条件组合，`logic=AND`（全部满足，默认）/ `OR`（任一满足）；每条规则 `{left, operator, right}`，运算符 `CONTAINS / NOT_CONTAINS / EQUALS / NOT_EQUALS / GT / GTE / LT / LTE / EMPTY / NOT_EMPTY`；旧版单条件 `{left, operator, right}` 自动兼容为一条规则（前端加载时迁移为 `rules`）；数字比较遇到非数字报「条件比较失败」；节点输出 `branch=true|false`、`rules` 判定明细、`passed / total / logic`。
- **失败重试**：`kb / ont / tool / llm / condition / output` 节点配置 `retryCount`（0~3，默认 0），执行失败（业务异常或运行异常）自动重试，重试前等待 50ms / 100ms / 200ms；`NodeRunVO.attempts` 记录实际尝试次数，成功/失败 summary 标注「重试 n 次后成功 / 重试 n 次后仍失败」。
- `output`：模板留空时取上游最近一个成功节点（llm / kb / ont / tool）的文本。
- 分支与失败语义：未命中分支及其下游标记 `SKIPPED`（「未命中分支，未执行」）；任一节点出错（重试耗尽后）即终止，后续节点 `SKIPPED`，本次运行 `status=ERROR` 并保留 `errorMsg` 与已执行节点明细；跑完没有任何输出节点到达也记 `ERROR`。

**循环 / 并行容器节点（P0 后端，零 DDL）**：节点类型新增 `loop` / `parallel`，配置在 `config`，内部子流程 `subGraph:{nodes,edges}`（不含 `start`，必须 ≥1 `output`，节点 id 不能与父容器同名，可放置 `approval`（P2）；容器最多嵌套 2 层；节点/连线总数含子流程递归 ≤60 / 120）。
- `loop`：`{mode:"COUNT|FOR_EACH|CONDITION", count?, items?, maxIterations?, breakRules?, collect?, subGraph}`。`COUNT` 执行 `count`（1~20）轮；`FOR_EACH` 遍历 `items`（`{{start.items}}`、`{{kb_1.hits}}` 等变量或静态数组 / JSON 数组 / 按行文本），项数需 ≤ `maxIterations`；`CONDITION` 每轮后判 `breakRules`（结构同条件节点 `{logic, rules[]}`），`maxIterations`（默认 10，1~20）内不满足则报错。每轮在独立 `ExecState` 中执行子流程（继承父 ctx + `{{环id.iteration/index/total/item/itemText}}`），结果取子流程 `output` 文本；`collect=append`（默认，非空轮次 `\n\n` 拼接）/`last`；节点输出 `text/count/iterations`，`NodeRunVO.children` 每轮一条（`nodeId=环id#轮次`、`type=iteration`）、`iterations=实际轮数`，提前退出在 summary 标注「条件命中提前退出」。
- `parallel`：`{branches:[{key,label?,subGraph}], join?, nOfM?, failMode?, timeoutMs?, mergeTemplate?}`。`branches` 2~4 个、`key` 唯一（`^[A-Za-z][A-Za-z0-9_]{0,19}$`）；每分支独立 `ExecState`，在专用有界线程池 `wf-par-*`（core 8 / max 16 / queue 64，不复用 SSE 的 `streamExecutor`）并发执行；`join=ALL`（默认）/`ANY`/`N_OF_M`（需 `nOfM` 1~分支数）；`failMode=FAIL_FAST`（默认，首个分支失败后不再等待其余分支）/`COLLECT`（汇总各分支错误）；`timeoutMs` 默认 60000（1000~300000），超时整体报错、未完成分支记 `SKIPPED`；`mergeTemplate` 可引用 `{{par_1.branches.<key>.text}}`，缺省按成功分支文本 `\n\n` 拼接；节点输出 `text/count/total/branches{key:{text,status,error?}}`，`NodeRunVO.children` 每分支一条（`nodeId=parid#key`、`type=branch`）。
- 变量：`VAR` 正则支持多级路径（最多 5 段，如 `{{par_1.branches.b1.text}}`），兼容 `{{节点.字段}}`；子流程节点可引用 `{{start.question}}` 与循环变量。
- 跨线程上下文：并行分支显式传播 `UserContext`（`KbService.search` / `ToolService` / `TraceService` 依赖登录上下文，缺失会报「未登录」）与 `TraceContext`（父线程 `fork` 出共享 traceId 的子上下文、工作线程 `attach/detach`，完成后 `merge` 汇回 span 与 tokens）；分支 tokens 与 `modelCalls` 在汇聚时合计；单次运行模型调用上限 100 次（超限报错）。
- 失败语义：容器失败时错误节点仍带 `children`（`ContainerFailure` 保留已执行轮次/分支明细）；容器节点自身支持 `retryCount`（重试会重新执行整个容器）。子流程内允许 `approval`：命中时整个运行暂停，审批通过后按路径从该轮 / 该分支断点续跑（详见下方 P2）。
- 校验：保存 / 发布 / 运行递归校验子流程（无环、可达性、条件边、`output` 不能连出等与顶层同口径，入口为所有无入边节点），错误信息含容器 / 分支定位。

**前端画布支持（P1 前端，基于 P0 后端）**：`frontend/src/views/Workflow.vue` 新增 `loop` / `parallel` 节点（调色板 10 类，id 前缀 `lp_` / `par_`，节点副标题显示模式 / 分支数与汇聚方式），选中后在右侧配置面板编辑：
- `loop`：模式单选（COUNT / FOR_EACH / CONDITION，切 FOR_EACH 自动填 `items={{start.items}}` 并把默认子流程输出模板切为 `{{lp_x.item}}`）、次数（1~20）、迭代项（变量 / 多行文本 / JSON 数组）、最大迭代（1~20）、收集方式、退出条件规则卡片（AND/OR，最多 10 条；为空时保存会自动省略 `breakRules`，因后端把非空 map 视为已配置而缺 `rules` 会报错——**保存/导出/序列化统一经 `sanitizeNodeConfigForSave` 递归清洗**）、「循环体子流程」统计与「进入子画布编辑」。
- `parallel`：分支卡片（key 输入失焦校验 `/^[A-Za-z][A-Za-z0-9_]{0,19}$/` 并自动去重、名称、增删 2~4 个、每个分支「编辑子画布」）、汇聚方式 ALL / ANY / N_OF_M（N_OF_M 显示 nOfM 1~分支数）、失败策略 FAIL_FAST / COLLECT、超时 1000~300000ms、合并模板、变量芯片含 `{{par_x.branches.<key>.text|status}}`。
- **子画布（画布内下钻，非新窗口）**：`enterSubgraph / exitSubgraph / exitToRoot` 把当前层节点/连线压入 `frameStack`，将 `config.subGraph` 归一化后载入同一 VueFlow 画布编辑；`serializeGraph` 自内向外把当前层注入父层容器/分支，撤销重做与「保存」覆盖整张工作流嵌套图；顶部出现子画布条（面包屑 `主流程 / 容器 / 分支`、点击「主流程」逐层写回一次返回、当前层级提示、返回上层）。子画布调色板仅保留 kb/ont/tool/llm/condition/output +（第 1 层）loop/parallel，新节点 id 自动避开祖先容器 id（后端禁止子流程节点与父容器同名）；第 2 层子画布隐藏 loop/parallel 与开始（人工审批仍可放置）；`upperVars` 在上层为循环时显示可复制的轮次变量芯片。子画布内支持节点配置、连线、自动布局（当前层）、删除节点、撤销重做（整图快照，执行后回到主流程）。
- **页面书签栏（TagsView）**：`App.vue` 在顶栏与内容区之间渲染 `.tabbar`；`watch(route.path)` 在进入非公开、非 `/` 路由时 `addTab`（`MENU_MAP` 取名称/图标，`tabAllowed` 按 `hasPerm` 过滤）；`localStorage.ai_tabs_v1 = { user, paths }` 按用户名持久化，刷新恢复、切换用户重置、退出登录清空；书签支持点击切换、`×` / 中键关闭（关当前跳相邻）、右键菜单与右侧 `⋯` 下拉的 关闭当前 / 关闭其它 / 关闭全部（始终保留置顶或当前书签）、滚轮横向滚动、激活书签自动滚入可见区。
  - **拖动排序**：书签 `draggable`，`dragstart` 记录 `dragPath`，`dragover` 按指针在目标左右半区设置 `dragOver`（`.drag-before / .drag-after` 蓝色插入线，源书签 `.dragging` 半透明），`drop` 重排 `tabs` 并 `saveTabs`；`dragend` 后 200ms 内忽略补发 click。
  - **收起 / 展开**：右侧按钮切换 `tabsCollapsed`（`ai_tabs_collapsed` 持久化）；收起态 `.tabbar.collapsed` 高度 32px，`visibleTabs` 仅保留当前页书签，隐藏关闭按钮与拖动，展开后恢复全部并滚入当前项。
  - **菜单配置**：齿轮按钮打开弹窗，按「业务菜单 / 系统管理」分组列出当前用户可见菜单，每行两个开关：固定书签 `pinned`、页面缓存 `cache`；「恢复默认」= 概览固定 + 工作流缓存；保存写入 `ai_menu_prefs_v1 = { path: { pinned, cache } }`（字段化存储便于后续扩展），并即时刷新书签的固定状态。`defaultPref / prefOf / saveMenuPrefs` 集中处理默认值与合并。
  - **页面缓存（keep-alive）**：`<router-view v-slot>` + `<keep-alive :include="cachedNames">` + `<component :is="Component" :key="cur.fullPath" />`；`ROUTE_COMP` 映射 path → 视图组件名，12 个视图均在 `<script setup>` 顶部 `defineOptions({ name })`；`cachedNames = tabs 中 cache=true 的组件名`（关闭书签或取消缓存时 include 收缩，keep-alive 自动销毁缓存）。默认仅 `/workflow` 开启缓存。`Workflow.vue` / `Ontology.vue` 的全局 keydown 监听改为 `onMounted + onActivated` 绑定、`onDeactivated + onUnmounted` 解绑，避免失活缓存页响应快捷键；`onActivated` 不重新拉数据（列表页默认不缓存，避免脏数据）。
  - **验收**：无头 Edge（CDP 9226，dev 5173）**38/38**：默认置顶与 3 个操作按钮、打开多菜单累积书签、前后插入线、拖动重排并写 localStorage、当前页不变、收起态仅显示当前书签/高度 32/刷新保持/展开恢复、菜单配置 12 项与默认开关、分组表头、固定书签去 ×、缓存页（工作流默认 / 知识库配置开启）离开再回来输入保留且不重复请求列表、未缓存页（工具）与取消缓存后的知识库输入重置、恢复默认生效；4 张截图确认。

- **调色板拖拽添加节点**：调色板按钮 `draggable`（只读 / 不可用类型禁用），`dragstart` 写入 `application/x-wf-node`（兼容 `text/plain`）；`.wf-canvas` 监听 `dragover / dragleave / drop`（拖入时 `.drag-over` 蓝色内描边）；drop 经 `screenToFlowCoordinate({ x: clientX, y: clientY })` 换算为流程坐标并居中放置（节点约 170×56）；`onCanvasDrop` 校验类型属于当前层 `paletteItems` 且未禁用（顶层重复 start 被忽略、外部文本忽略）；点击添加保留，子画布同样可拖入（审批可拖、不含 start）。
- **运行明细递归树**：`frontend/src/components/NodeRunItem.vue`（自引用 SFC）按 `NodeRunVO.children` 递归渲染；key 用「路径前缀 + nodeId」避免不同分支下同名节点（如两个分支都有 `lp_1`）冲突；loop 头部显示 `N 轮`、parallel 显示 `N 分支`，子项 `type=iteration|branch` 有独立图标/标签；「全部展开 / 收起」与 `markErrorsExpanded` 递归覆盖所有层级。
- 验证：前端 `npm run build` 通过；无头 Edge（CDP 9223）针对临时后端 18080 + Vite 5176 的种子工作流（`loop → parallel`，分支 B 内嵌 `loop`）执行 UI 验收 44/44 通过（节点面板/配置面板/子画布下钻与面包屑/嵌套上限隐藏/上层变量/子画布增删节点/分支增删/保存持久化嵌套图/试运行明细递归树/展开收起/撤销重做），测后已删除临时工作流与脚本。

**P2 容器内审批断点续跑 + 画布复制粘贴（零 DDL、无新依赖）**：
- 校验：仅保留「子流程不含 `start`」；`approval` 可放在任意层子流程（循环每轮 / 并行每分支 / 嵌套 2 层 / 串联多个）。
- 节点路径 `path`：顶层 `节点id`；循环轮次前缀 `lp_1#<i>/`（i 从 1 起）；并行分支前缀 `par_1#<key>/`。`handleApproval(n, path, st)` 按 `path` 查 `Memo.decisions`：无记录 → 写 `WAITING` 明细并抛 `SuspendSignal`；`APPROVE` → 写 `SUCCESS` 明细（`durationMs = decidedAt - requestedAt`）并把 `{decision, comment, approver, text}` 写入 ctx；`REJECT` → 写 `ERROR` 明细并抛 `RejectSignal`。
- 中断信号穿透执行栈：`InterruptSignal`（`path / node / requestedAt / elapsed / pendingRun`）不是 `Exception` 业务错误，不触发重试、不打印栈；`executeNodes` 捕获后先 `wrapContainerSignal` 累加容器耗时并把容器明细补成 `WAITING`（驳回则 `ERROR`，子项挂 `pendingRun`）；`execLoop` 把中断包成该轮 `iteration` 明细（`第 i 轮`，驳回 ERROR）；`execParallel` 收到暂停 / 驳回立即停止等待其它分支（取消未完成 future）并把该分支标 `待审批` / `执行失败`；`runSubGraph` 透传信号。顶层 `doRun` 捕获 `SuspendSignal` → run `WAITING` + `resume_json` 快照 + 建 `workflow_approval`；捕获 `RejectSignal` → run `REJECTED`、后续节点 `SKIPPED`、`outputText=""`、`errorMsg` 写驳回原因（已执行明细保留）。
- 断点重放：`ResumeSnapshot` 新格式记录 `question / inputs / source / submitterId / t0 / modelCalls`、`memo.entries`（叶子节点 `kb/ont/tool/llm/condition/output` 成功结果：`run / out / outputText / promptTokens / completionTokens`）、`decisions`（`path → {decision, comment, approverName, requestedAt, decidedAt}`）、`elapsed`（各容器帧累计耗时）、`pausedPath / pausedNode / pausedRequestedAt`；旧格式快照（`ctx / runs / outputs / promptTokens / completionTokens`）读取时 `convertLegacySnapshot` 转成 `memo` 条目。`resume()` 用 `findApprovalNodeByPath(graph, path, pausedNode)` 逐段解析 `lp_1#轮次` / `par_1#key` 递归定位审批节点（不在当前图中则报「断点节点不在当前工作流中」），写入该 `path` 的 `ApprovalDecision` 并先 `approvalMapper.decide`，随后从第 0 个节点重放：命中 `memo.entries` 直接填 `runs / ctx / outputs` 并累加 tokens（不重复调模型 / 检索 / 工具，循环每轮按 `path` 独立记忆结果不变）；遇到下一个审批再次 `SuspendSignal` → 新快照 + 新审批任务（串联）；正常结束 → `SUCCESS / ERROR` 并回写 `resume_json / current_node = NULL`（`WorkflowRunMapper.updateResume`）；`RejectSignal` → `REJECTED` 其余节点补 `SKIPPED`。
- 前端：子画布调色板允许 `approval`（深度 >0 仅去 `start`，深度 ≥2 再去 `loop / parallel`）；`Workflow.vue` 新增 `clipboardNode / pasteSeq`，支持 Ctrl+C / Ctrl+V 与配置面板「复制」按钮（开始节点不可复制，容器类型受当前深度限制）；`pasteNode` 用 `nextNodeId(type)` 避开现有节点与祖先容器 id，容器节点经 `rewriteVarRefs(config, 旧id, 新id)` 把 `{{旧id.` 递归重写为 `{{新id.` 后 `normalizeNodeConfig`，连续粘贴按 `48px` 递增偏移并自动选中；`NodeRunItem.vue` 增加 `WAITING` 状态徽标（琥珀色 / `待审批`），等待中的容器子项 `childBadge` 不显示计数。
- 验收：接口端到端 93/93（顶层通过/驳回、循环 COUNT 2 轮逐审批、第 2 轮驳回、FOR_EACH 逐项审批、并行单分支与双分支串联审批、嵌套 loop→loop、嵌套后串联顶层审批、同轮两审批串联、审批前 KB 检索记忆重放、子流程校验回归、角色权限回归）；无头 Edge UI 39/39（子画布审批节点与调色板、审批配置与提示、Ctrl+C/V 复制审批节点与容器节点、自引用变量重写且原容器不变、撤销/重做、试运行 `WAITING` 明细树展开显示「第 1 轮」「等待子流程内人工审批」）。临时工作流已删。
- 拖拽添加节点验收（12-21）：无头 Edge（CDP 9223，dev 5173 + 后端 8080）17/17 通过（调色板 `draggable`、拖拽 MIME、画布 `.drag-over` 高亮、drop 生成 `llm_2` 且落点误差 ≤2px、未保存标记、重复 start 被拒、子画布拖入审批 `appr_2`、概览升级路线 M0–M8 已上线 + M9 下一步）；已验证后未保存，演示工作流保持干净。

**P3 编排进阶 · subflow 子工作流节点（零 DDL、无新依赖）**：
- 引擎新增 `NODE_SUBFLOW`（`WorkflowEngine`）：节点配置 `{workflowId, question（支持 {{变量}}）, inputMapping:{key:模板}, timeoutMs(1000~300000, 默认 60000)}`；保存时 `validateSubflowConfig` 校验目标工作流存在、**已发布**、非自身、入参映射为字符串模板、超时范围；`WorkflowService.options()` 增加 `workflows`（已发布列表 `{id,name,code}`）供画布下拉（`GET /api/workflows/options`）。
- 执行（`execSubflow`）：在线程池中带超时递归调用目标工作流（复用 `doRun`，`source=SUBFLOW`），把 `question` 与 `inputMapping` 渲染后作为目标 `start` 节点输入；目标 `outputText` 作为本节点 `text`，另暴露 `answer/runId/status/workflowName/workflowCode` 供下游变量引用；tokens 累计到父 run；`NodeRunVO.children` 挂目标流程逐节点明细（可在运行记录里展开），`summary` 记子流程名称 / 状态 / 耗时。
- **嵌套与递归防护**：`InheritableThreadLocal` + 线程安全 `Deque<Long>` 共享跨线程调用栈（`run()` 入口与 finally 清空，避免异常残留），`MAX_SUBFLOW_DEPTH=2`；进入时检查目标是否已在调用链（防 A→B→A）、深度超过 2 直接拒绝并写明确错误（「嵌套超过 2 层，已拒绝调用」）。注意这与容器内嵌子图的 `MAX_SUBGRAPH_DEPTH` 是两套独立机制。
- 前端 `Workflow.vue`：调色板 / `NODE_META` / `ID_PREFIX` / `NODE_VARS` / `defaultConfig` 加 `subflow`（图标 `Share`、紫色系样式），画布节点显示目标工作流名，配置面板含目标工作流下拉（排除自身）、提问模板、输入映射键值编辑、超时与「嵌套最多 2 层，递归调用与超过层数会被拒绝」提示；`options.workflows` 随页面加载；顶部说明文案补「/ 子工作流」。
- 验收：接口构造 LEAF / L2 / L1 / L0 四层链——`L1 → L2 → LEAF` 两层嵌套 `SUCCESS` 且 `children` 明细完整（3 层节点树），`L0 → L1 → L2 → LEAF` 第三层 `ERROR` 且错误信息为「嵌套超过 2 层」；无头 Edge 画布确认 subflow 节点、目标工作流名与配置面板四项。临时工作流已删。

**工作流型智能体（M4 二期）**：`agent.workflow_id`（`sql/15_agent_workflow.sql` + 启动自动补列）非空时，`POST /api/agents/chat` 不走 RAG / 工具 loop，而是把问题作为 `start.question` 调用 `WorkflowService.runByAgent(workflowId, question)`（`source=AGENT`，按当前用户校验工作流可见性，工作流停用报错），工作流 `outputText` 作为 assistant 回答落库（`model="workflow"`、`modelName="工作流 · {名称}"`），会话/多轮与普通智能体一致；`AgentReq/AgentVO` 增加 `workflowId`（VO 另回 `workflowName`），绑定时校验工作流存在且可见（越权绑定 400），传 null 解绑回到常规智能体；智能体配置弹窗选择工作流后隐藏提示词/模型/知识库/本体域/工具/召回字段（配置保留但不参与执行）；列表卡片显示「工作流 · 名称」标签。

**演示工作流**：`DataInitializer.ensureWorkflowDemo()` 在 `workflow_def` 为空时写入 `contract-risk-flow`「合同风险分析（演示）」（集团总部，草稿）：`start → kb_1（合同审查制度库）→ ont_1（合同域）→ llm_1 → cond_1（文本包含「异常」？）→ out_yes / out_no`，7 节点 7 连线，可直接试运行。
权限：`workflow:view`（菜单）/ `workflow:edit` 授 `ADMIN / MODELER / ORG_ADMIN`；试运行与运行记录只需 `workflow:view`。
安全提示：开放 API 仅凭 `X-API-Key`（明文存 `workflow_def.api_key`，目前无过期 / 限流 / IP 白名单），请仅在可信内网使用并定期「重置 Key」；`/api/open/**` 在 `WebConfig` 中免登录放行，由 `WorkflowService.runOpen` 自行校验。

### 提示词模板与 Skill 打包（P4）

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/api/prompts` | `prompt:view` | 提示词模板列表，支持 `?keyword=&scene=&status=`（按名称 / 编码 / 说明 / 内容模糊、场景、状态过滤，按更新时间倒序）；每项带 `variables`（由内容中 `{{变量}}` 自动提取） |
| GET | `/api/prompts/{id}` | `prompt:view` | 模板详情（含 `content` / `version` / `variables`） |
| POST | `/api/prompts` | `prompt:edit` | 新建模板 `{orgId?, code, name, scene, description?, content, status?}`；`code` 全局唯一（`^[A-Za-z][A-Za-z0-9_-]{1,63}$`），内容 ≤8000 字，`scene` 仅 `AGENT / QA / WORKFLOW / JUDGE / OTHER`；创建即 `version=1` 并写 v1 版本快照 |
| PUT | `/api/prompts/{id}` | `prompt:edit` | 编辑模板（`code` 不可改）；**仅内容变化时** `version+1` 并新增一条版本快照（记变更说明与操作人），只改名称 / 说明 / 场景等元数据不升版本 |
| DELETE | `/api/prompts/{id}` | `prompt:edit` | 删除模板及其全部版本快照 |
| GET | `/api/prompts/{id}/versions` | `prompt:view` | 版本历史（倒序，含 `version / content / changeNote / createdByName / createdAt / current`） |
| POST | `/api/prompts/{id}/versions/{version}/rollback` | `prompt:edit` | 回滚：把目标版本内容写回当前内容并**生成新版本**（不覆盖历史，变更说明「回滚至 vN」）；内容已一致时返回 400「无需回滚」 |
| POST | `/api/prompts/render` | `prompt:view` | 渲染预览 `{content?, id?, version?, variables:{name:value}}`：传 `content` 直接渲染，否则按 `id` + 可选 `version` 取模板 / 历史快照；返回 `{rendered, variables, missing}`，值为 null / 空白字符串的变量保留 `{{name}}` 占位符并列入 `missing` |
| GET | `/api/prompts/{id}/export` | `prompt:view` | 导出 Skill 包（`application/octet-stream` 下载，文件名 `{code}-v{version}.skill.zip`） |
| POST | `/api/prompts/import` | `prompt:edit` | 导入 Skill 包（multipart 字段 `file`，≤2MB）：支持 `.skill.zip` / `skill.json` / `SKILL.md`；返回 `{prompt, codeRenamed, originalCode}`；编码冲突自动追加 `_2/_3…`（`codeRenamed=true`），非法编码自动规范化，缺编码由名称生成 / `skill-时间戳` |

**提示词口径**：变量占位符语法 `{{变量名}}`（`^[A-Za-z_][A-Za-z0-9_.\-]*$`，允许点号 / 连字符），`PromptTextUtils.extractVariables` 去重保序提取；`render` 中空白值（`null` / 空串 / 全空白）与前端预览口径一致，保留占位符并记入 `missing`，前端 Agent 页填入时另提示「剩余变量」。内容变更才升版本 + 写快照，回滚 = 生成新版本，历史永不覆盖；版本号从 1 递增，唯一键 `(prompt_id, version)`。表结构 `ai_prompt` / `ai_prompt_version`（`sql/27_p4_prompt_skill.sql`，`DataInitializer.ensurePrompt*` 启动自动建表 / 授权 / 写入 5 条演示模板：`risk-qa-assistant`（AGENT，`{{agentName}}`）、`contract-review-assistant`（AGENT，无变量）、`kb-qa-cite`（QA，`{{kbNames}}`）、`eval-judge-rubric`（JUDGE，`question / expectedAnswer / answer`）、`workflow-approval-brief`（WORKFLOW，`{{workflowName}}`），各带 v1 快照；仅表为空时写入，已有数据不覆盖）。权限点 `prompt:view`（菜单）/ `prompt:edit`（按钮）授 `ADMIN / MODELER / ORG_ADMIN`，`VIEWER` 默认无。

**Skill 包格式**（`.skill.zip`，`ZipOutputStream` UTF-8，单包 ≤2MB）：
- `skill.json` 清单：`{format:"ai-platform-skill", formatVersion:1, code, name, scene, description, version, content, variables, exportedAt, exporter}`；导入时 `format` 非空且不等于 `ai-platform-skill` 拒绝，`formatVersion` 目前仅 1。
- `SKILL.md` 可读版：YAML frontmatter（`name / description / scene / code / version / format / formatVersion`）+ `## 系统提示词`（正文）+ `## 变量`（变量列表）。导入 markdown 时取「`## 系统提示词`」到下一个 `## 变量` 之间的内容，保留正文内部自带的 `##` 小标题；`## 变量` 缺失则取到文件末尾。
- 导入优先级：PE 魔数（`PK`）按 zip 解压（最多 64 个条目 / 单条 1MB / 总量 2MB），否则按文本解析 JSON 或 Markdown；无法识别 / zip 损坏 / 空内容均返回 400。导入新建模板为 v1 并写快照，版本快照说明记「从 Skill 包导入（原始版本 vN）」；编码冲突自动重命名并返回 `originalCode`。
- **前端**：「提示词」菜单 `/prompt`（`Prompt.vue`，`prompt:view`）——Hero（模板 / 启用 / 含变量 / 场景数 chips）+ 刷新 / 导入 Skill（`.zip/.json/.md`，≤2MB）/ 新建提示词；筛选栏（关键词 / 场景 / 状态）；表格列（名称 + 编码、场景标签、内容预览、变量 chips、版本、状态、更新时间、操作：编辑 / 版本 / 导出 Skill / 删除）；编辑弹窗左侧内容编辑（`@input` 实时识别变量、8000 字计数、变更说明）+ 右侧「变量示例与预览」（示例值自动填充 AGENT / QA / WORKFLOW / JUDGE 常见变量，深色 `<pre>` 实时渲染，未填示例的变量保留占位符并给出提示）；版本抽屉展示历史版本（当前版本标记、变更说明、内容、复制、回滚需确认）；导出走 blob 下载，导入成功后提示新编码或「自动重命名」。**智能体页** `/agent` 新建 / 编辑弹窗系统提示词上方新增「从提示词库选择」：弹窗列出启用模板（搜索名称 / 编码 / 说明、变量 chips、内容预览），选中后按已填名称 / 已选知识库渲染 `{{agentName}}` / `{{kbNames}}` 并填入提示词（已有内容时二次确认覆盖），未解析变量保留并提示。概览升级路线 M10「提示词与插件生态」显示「进行中」（提示词模板 / 版本管理 / Skill 打包已上线，插件包 P5 规划中）。

### 运行追踪 / 效果评测（M5）

**权限**：`observe:view` 看追踪、`eval:view` 看评测；写操作（启动评测 / 删除 / 清理追踪）需要 `eval:edit`。授 ADMIN / MODELER / ORG_ADMIN，VIEWER 默认不可见。

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/observe/traces?scene=&limit=` | `observe:view` | 追踪列表（最近 N 条；scene 可筛 `AGENT_CHAT` / `KB_QA` / `WORKFLOW_RUN`） |
| GET | `/api/observe/traces/{traceId}` | `observe:view` | 详情 `{run, spans}`：阶段 span 含 kind / 相对起点 start_ms / duration_ms / status / detail_json |
| GET | `/api/observe/stats` | `observe:view` | 总量 / 失败数 / 近 24h / 平均耗时 / 按场景统计 |
| DELETE | `/api/observe/traces?days=30` | `eval:edit` | 清理过期追踪（span 一并清理孤儿记录） |
| GET | `/api/eval/datasets` | `eval:view` | 评测集列表 |
| GET | `/api/eval/options` | `eval:view` | 可选知识库 / 智能体（沿用数据范围） |
| POST/PUT/DELETE | `/api/eval/datasets[/{id}]` | `eval:edit` | 评测集 CRUD，创建/编辑可整组带 `cases[]`（question / expectedAnswer / keywords / expectedChunkIds / sort），最多 50 条 |
| GET | `/api/eval/datasets/{id}/cases` | `eval:view` | 用例列表 |
| POST | `/api/eval/datasets/{id}/run` | `eval:edit` | 启动评测（异步，返回 `status=RUNNING` 的 run，前端轮询 `/runs/{id}`） |
| GET | `/api/eval/runs[/{id}]` | `eval:view` | 运行列表 / 详情（详情含 `results[]` 逐条结果，含 `judgeScore/judgeReason/judgeModel/humanScore/humanComment`） |
| DELETE | `/api/eval/runs/{id}` | `eval:edit` | 删除运行及结果 |
| PUT | `/api/eval/results/{id}/annotate` | `eval:edit` | 人工标注单条结果 `{humanScore: 1 赞/0 中/-1 踩/null 清除, humanComment?}`，同步刷新运行 `human_reviewed` |
| POST | `/api/feedback` | 登录即可 | 线上反馈 `{bizType: QA/AGENT, refId: traceId, score: 1 赞/-1 踩/0 撤销, comment?, question?}`；按 `biz_type+ref_id+user_id` 唯一，重复提交覆盖修改；返回该回答反馈汇总 |
| GET | `/api/feedback/detail?bizType=&refId=` | 登录即可 | 某条回答反馈 `{myScore,myComment,up,down,goodRate}`（未反馈时 myScore/goodRate 缺省） |
| GET | `/api/feedback/stats?bizType=` | 登录即可 | 全局好评率 `{up,down,total,goodRate}`；bizType 可选 |
| GET | `/api/feedback/list?bizType=&score=&limit=` | 登录即可 | 反馈明细列表（仅有效赞/踩，排除已撤销 `score=0`）：`[{id,bizType,refId,username,score,comment,question,createdAt,updatedAt}]`；`score=1` 点赞 / `-1` 点踩，可按 bizType（QA/AGENT）过滤，`limit` 默认 100 上限 200，按最近更新倒序 |

**追踪埋点**：`TraceContext`（ThreadLocal）在 `AgentChatService.chat`、`RagQaService.qa`、`WorkflowEngine.run` 入口开 trace（UUID），阶段用 try-with-resources 的 `span(kind,name)` 包住知识库检索 / 本体召回 / 模型调用 / 工具调用 / 工作流节点，自动记录相对起点、耗时、状态与明细 JSON（tokens / 命中数 / 工具入参等，截断 2000 字）；嵌套调用（智能体 → 工作流）共享 traceId、span 挂到当前父 span，tokens 汇总到根；请求结束由 `TraceService.finish` 落库（失败仅 warn，不影响主链路）。`ChatVO` / `QaVO` 回传 `traceId` 便于从回答跳到追踪。

**评测指标**：关键词覆盖率 = 答案命中 `keywords`（逗号/中英文逗号/分号/换行分隔）的比例；引用有效率 = QA 场景 `citationCheck.valid` 为真的用例占比（智能体场景不计）；召回@K = 标注 `expectedChunkIds`（知识库切片 id，逗号分隔）的用例中命中比例；无答案率 = `model=none` 占比；另统计平均 / P95 耗时与平均 prompt / completion tokens。**LLM-as-judge**（`JudgeService`）：每条成功用例调默认对话模型按「问题 + 参考答案 + 实际回答」输出 `{"score":0~10,"reason":...}`（兼容 ```json 包裹），归一化 0~1 存 `judgeScore`，运行汇总 `avgJudgeScore/judgeCount`；模型未配置 / 超时 / 解析失败返回 null 跳过该条，**不影响上述规则指标**；配置 `app.eval-judge`（`EVAL_JUDGE_ENABLED` 默认 true、`EVAL_JUDGE_TIMEOUT_SECONDS` 20、`EVAL_JUDGE_MAX_SCORE` 10），`EVAL_JUDGE_ENABLED=false` 可彻底关闭。**人工标注**：逐条 `humanScore`（赞/中/踩）+ 备注，运行汇总 `human_reviewed`。**线上反馈**（`com.aiplatform.feedback`）：知识库问答 / 智能体回答下方的反馈条以 `traceId` 为锚点（历史回答无 traceId 不显示），点赞/点踩/备注经 `ai_feedback` 表按 `(biz_type, ref_id, user_id)` 唯一约束实现可改，好评率 = 赞/(赞+踩)。评测按真实链路跑模型，用例数 ≤50、单集按异步任务执行（复用 `streamExecutor`），每条结果带 `traceId` 可在「运行追踪」按 id 查。DDL 见 `sql/25_eval_judge_feedback.sql`（`DataInitializer` 幂等补列 / 建表）。

## 前端页面

- **全局导航**：侧边菜单支持收缩 / 展开——顶栏左侧按钮切换，展开 228px（图标 + 名称 + 模块标签），折叠 74px 仅图标栏（悬停 Tooltip 显示名称、隐藏标签与分组文字，状态点纵向排列）；状态写入 `localStorage`（`ai_sidebar_collapsed`）刷新后保留
- **统一视觉**：`styles.css` 定义字体栈（MiSans / HarmonyOS Sans SC / PingFang SC / Microsoft YaHei UI 优先，等宽 JetBrains Mono / Cascadia Code / Consolas）、Element Plus 主题变量（主色 `#3b6cf6`、8px 圆角、13px 基础字号、弹窗 16px 圆角、表格浅灰表头、细滚动条）与共享 `.page-hero` / `.page-chip` 页面头部样式（渐变图标块 + 标题 / 说明 + 统计 chips + 操作区）；知识库、智能体、工具、系统管理各页统一使用该头部。全局 `.el-form-item__label { white-space: nowrap }` 防止标签换行，弹窗 `label-width` 按标签长度设置（4 字 92~96px、5~6 字 108px）
- **登录** `/login`：演示账号点击填入；登录同时保存 access / refresh token，接口返回 401 时自动用 refresh token 静默换新并重放请求；连续输错达阈值时提示剩余锁定时间
- **概览** `/overview`：渐变 Hero（按时段问候、账号摘要、快捷入口按钮：开始对话 / 本体建模 / 知识库 / 工作流编排 / 工具配置 / 效果评测，MySQL / Neo4j / Redis 状态面板）、三组统计卡片（本体资产 5 项 + 知识与智能 5 项：知识库 / 文档 / 切片 / 智能体 / 工具 + 编排与评测 6 项：工作流 / 工作流运行 / MCP 服务 / 评测集 / 评测运行 / 用户反馈），卡片可点击跳转对应页面（本体卡片带 `?focus=` 定位高亮；MCP 服务直达 `/tool?tab=mcp`；工作流运行直达 `/observe?scene=WORKFLOW_RUN`；用户反馈打开明细抽屉，展示赞 / 踩标签、问题、备注、来源、用户与好评率，可按赞踩 / 来源筛选），无权限时提示且箭头置灰；升级路线卡片（M0–M9 已上线，M10「提示词与插件生态」下一步：提示词模板与版本管理 / Skill 打包 / 插件包等）
- **本体管理** `/ontology`：工具栏卡片化（域选择 + 新建/删除域 + 数据源 / SQL 映射 / 指标规则 / 刷新 / 重建图索引）；左栏「模型定义」（对象类型带颜色徽标与实例数、关系类型以胶囊展示源 → 目标约束）；中间为 **3D 知识图谱画布**（`components/OntologyGraph3D.vue`，Canvas 透视投影 + 3D 力导向布局，深空背景 / 星点 / 轨道环装饰）：球体发光节点（大小随关联数与属性数变化）、深度雾化、边箭头与选中/关联关系标签；支持自动旋转、拖拽旋转（带惯性）、滚轮缩放、悬停提示（名称 / 类型 / 关联数 / 属性数）、点击节点 / 关系选中并联动右栏、类型图例点击筛选高亮、右侧控制条（重置视角 / 自动旋转开关 / 放大 / 缩小 / 标签开关 / 视角回正），布局稳定后自动取景保证整图完整显示；画布头部展示域名称/编码/描述与类型·关系·实例·边统计，左下方悬浮「实例 / 关系」按钮；右栏常驻属性面板（节点：类型徽标、属性表、可点击的关联关系列表、编辑/删除；关系：可点击的源/目标实体；未选中时展示引导）；支持 `?focus=domains|types|relations|instances|edges` 高亮定位；工具栏「数据源」抽屉（数据源 CRUD + 测试连接）与「SQL 映射」抽屉（映射 CRUD + 手动同步/结果弹窗/同步日志，可勾选「清理源端」）；只读用户看不到任何写按钮，仍可查看列表与日志；右侧节点详情新增「让智能体解读这条异常 / 问智能体」入口：点击打开「智能体解读」抽屉（440px），种子卡片显示类型 / 名称 / 异常描述 / 严重程度 / 实测值 / 阈值，自动发送首轮解读问题（流式输出 + 阶段状态、停止生成、失败重试、底部显示图谱依据实体/关系数、模型与 tokens），输入框可继续追问（Enter 发送 / Shift+Enter 换行，只读不改图）；回答末尾「采纳为修复建议」→ 修复采纳对话框（`OntologyFixAdoptDialog`：来源异常卡片、自动推导的修复项与规则依据、目标值可编辑、建议原文折叠、变更说明 / 审批角色 → 丢弃草稿 / 仅保存草稿 / 保存并提交审批）；治理抽屉「变更与发布」Tab 新增「待审批数据修复」卡片（`OntologyFixDiff` 展示 原值 → 修复值）与「修复草稿」卡片（编辑并提交 / 丢弃），审批记录区分「数据修复」标签并展示已应用修复数；实例视图表头支持勾选异常行（最多 20 条）并出现「批量解读异常 (n)」按钮，打开「批量聚合解读 · 只读」抽屉（多条异常 chip + 聚合追问）；指标规则弹窗可切换「文本比较 / 跨字段比较（同一实例）」并填目标文本 / 合规值 / 对比属性 / 修复属性；审批记录对 `REJECTED/CANCELED` 的数据修复单显示「一键重提」
- **系统管理**（仅授权可见）：
  - 组织管理 `/system/orgs`：渐变 Hero + 统计 chips（组织总数 / 根组织 / 层级 / 启用 / 停用）；组织树卡片（按名称 / 编码搜索过滤、展开全部 / 收起全部、按层级配色渐变头像、编码 / 状态 / 层级 / 下级数 / 排序、层级虚线引导、悬停操作：加下级 / 编辑 / 删除）；新增/编辑弹窗（上级组织、编码、名称、排序、状态）
  - 用户管理 `/system/users`：Hero + 统计 chips（用户数 / 启用 / 停用 / 可选角色）；筛选条（关键字 / 组织 / 状态）；表格展示头像 + 姓名 + 登录名、组织胶囊、角色标签、手机、状态、最后登录；新增、编辑（组织、角色、状态）、重置密码、删除；列表按当前用户数据范围自动过滤
  - 角色权限 `/system/roles`：Hero + 角色 / 权限点 / 权限模块计数；角色表（角色头像与编码、数据范围胶囊、权限点数、用户数、状态；ADMIN 显示「内置不可改」）；编辑弹窗内权限点按模块双列卡片勾选 + 全选，选择数据范围与状态
  - 模型配置 `/system/ai`：Hero + 配置数 / 启用 / 默认模型 chips；模型列表（配置图标与默认标记、供应商胶囊、接口地址、模型胶囊、脱敏 Key、温度 / max_tokens、状态），新增/编辑弹窗（DeepSeek 预设、自定义 OpenAI 兼容、温度与 max_tokens、默认与启用开关）、测试连接（弹窗内或行内）、设为默认、删除
- **知识库** `/knowledge`：Hero（知识库数 / 文档数 / 切片数 chips + 知识库切换 / 刷新 / 新建 / 编辑 / 删除）+ 当前库信息条（编码、描述、文档与切片数）；文档上传（docx / pdf / txt / md）、文档表（类型 / 大小 / 字数 / 切片数 / 时间）；切片明细抽屉（正文 + 表格渲染）；右栏双标签：**检索测试**（模式标签显示「混合检索 · BM25 + 向量（模型名）」或「BM25 关键词」，右侧显示向量服务状态 `向量服务：{模型/未启用} · 待补齐 N 片` 与 `重建向量` 按钮（`knowledge:edit`）；命中片段卡片显示来源徽标 `BM25` / `向量`、分项 `BM25 分` / `余弦` 与融合总分（悬停总分显示分项说明）、章节路径、表格渲染；向量回退时显示 `vectorNote` 提示条）与 **AI 问答**（工具栏可选对话模型，默认选中系统默认模型，下拉展示模型名 / 具体模型 / 默认标记；**流式输出**：回答逐段实时渲染并带流式光标、头部「生成中」标签、等待文案「正在检索并生成回答…」；回答里的 `[n]` 渲染为可点击引用胶囊，点击滚动定位并高亮对应片段；无效编号标红划线并显示橙色警告条，完全未标引用也提示；引用片段列表标「已引用 / 未引用」；展示模型名、token 数与检索模式/向量回退提示）
- **提示词** `/prompt`（P4，`prompt:view`）：Hero（模板 / 启用 / 含变量 / 场景数 chips）+ 刷新 / 导入 Skill / 新建提示词；筛选栏（关键词 / 场景 / 状态）；表格列（名称 + 编码、场景标签、内容预览、变量 chips、版本、状态、更新时间、操作：编辑 / 版本 / 导出 Skill / 删除，写按钮按 `prompt:edit` 显示）；编辑弹窗左侧内容编辑（实时识别变量 + 变更说明）右侧变量示例与实时预览（缺失变量保留占位符并提示）；版本抽屉查看历史版本 / 复制 / 回滚（需确认，生成新版本）；导出 Skill 下载 `.skill.zip`，导入 `.zip/.json/.md` 后提示模板编码（冲突时提示已自动重命名）
- **智能体** `/agent`：左栏智能体列表（名称 / 所属组织 / 模型 / 绑定标签，工作流型显示「工作流 · 名称」，人工引用模式显示「工具 n · 人工引用」，有 `agent:edit` 可新建、编辑、删除）；右栏对话区：头部展示绑定摘要与工具调用方式、历史会话下拉（切换 / 清空）、新会话、删除会话；欢迎页带示例问题；**流式对话**（调用 `POST /api/agents/chat/stream`：发送后立即渲染 assistant 占位气泡，显示过程状态 `正在连接… / 正在检索知识库与本体… / 正在生成回答… / 正在思考并调用工具… / 正在调用工具：xxx…`，文字逐段追加并带闪烁光标，完成后回填完整 `ChatVO` 并落库；失败时移除占位气泡并提示错误、还原输入与引用工具；流式过程由 `src/api/stream.js` 的 `postSse` 处理，遇 401 自动 refresh 重试一次，超时 180s）；消息气泡区：assistant 消息显示模型与 token、可展开「引用片段（n）」「本体依据（实体 n · 关系 m）」「工具调用（n）」（工具名 / 编码 / 触发来源 人工引用或模型自动 / 成功失败 / 入参 / 结果），user 消息下方显示「引用工具 · 名称」标签；`MANUAL` 模式输入区上方出现绑定且启用的工具 chips（可多选，发送后清空），未选工具时普通问答；输入框 Enter 发送、Shift+Enter 换行；新建/编辑弹窗：名称、所属组织、描述、**绑定工作流（可选，clearable，选中即工作流型智能体；绑定后隐藏下方提示词/模型/知识库/本体域/工具/召回字段，提示词等配置保留但不参与执行）**、系统提示词、对话模型、绑定知识库（多选）、绑定本体域（多选，可绑定多个域合并检索）、可用工具（多选）、工具调用方式（模型自动 / 人工引用）、知识库/本体 TopK、启用状态；系统提示词上方可点「从提示词库选择」打开模板选择弹窗（搜索 + 变量 chips + 使用，填入时按已填名称 / 已选知识库替换 `{{agentName}}` / `{{kbNames}}`，已有内容先确认覆盖）；多域绑定时「本体依据」实体行前会显示所属域小标签；预置只读「异常解读助手」（仅绑合同管理本体域、无知识库/工具），由图谱解读入口按名称调用，对话携带 `seed` 时按种子实例邻域召回并在追踪中记为 SEED 模式
- **工具** `/tool`：Hero + 统计 chips（工具数 / 内置 / HTTP / 启用）；工具列表卡片头部支持搜索名称 / 编码；列表展示名称 / 编码 / 类型内置或 HTTP / 所属组织 / 说明 / 配置摘要 / 参数数 / 状态；新建 / 编辑弹窗（HTTP 工具：名称、组织、编码、说明、请求地址、方法、请求头、参数定义；请求头已有值时显示「已加密」标签，输入框留空表示保持原值，不回显明文；表单提示内网拦截与白名单说明；内置工具仅可改名称 / 说明 / 状态）；测试调用弹窗（按参数定义生成表单、展示成功 / 失败与结果、耗时）；调用日志抽屉（按工具筛选、最近 100 条，来源列显示「智能体 · 名称（人工引用 / 模型自动）」「接口测试」或「工作流调用」，查看入参与结果）；`tool:edit` 控制写按钮，无权限用户看不到写按钮（VIEWER 默认无 `tool:view`）；页签分为「工具列表 / MCP 服务」，统计 chips 含 MCP 工具 / MCP 服务数；**MCP 服务页签**展示服务 / 端点 / 认证方式 / 工具数 / 最近同步（失败显示 lastError）/ 操作（测试连接、同步工具、编辑、删除，`tool:mcp` 控制）；新建 / 编辑弹窗支持名称、组织、端点、认证 NONE / Bearer（令牌留空保持）/ 请求头（已保存值显示「已加密」、留空保持，支持增删行）、状态与弹窗内测试连接；MCP 工具行显示 `MCP` 标签与「服务名 · remoteName」，编辑弹窗仅可改名称 / 说明 / 状态（编码与参数只读）
- **工作流** `/workflow`（M4）：Hero + 统计 chips（工作流数 / 已发布 / 草稿）+ 刷新 / 新建；三栏布局——左栏工作流列表（搜索、状态徽标 草稿 / 已发布 / 已停用）；中间画布（Vue Flow）：工具栏「撤销 / 重做（Ctrl+Z / Ctrl+Y，最多 60 步；也支持 Ctrl+Shift+Z）/ 自动布局（按连线层级左→右分列、同列按上游平均纵坐标排序并垂直居中，拖拽/增删/配置修改自动记入历史）/ 导入 JSON（校验 nodes/edges 与节点类型后替换画布，可撤销）/ 导出 JSON（下载 `{code}.workflow.json`，含 code / name / description / exportedAt / graph）/ 适应画布 / 保存 / 试运行 / 发布 | 取消发布 / API 调用 / 运行记录 / 编辑信息 / 删除」，左侧节点面板 7 种节点（开始节点已有则禁用），按类型分色卡片节点，拖拽节点面板到画布或点选添加（自动选中并定位到空白处），从节点手柄拖到另一节点建立连线（自动防环，条件节点有「是 / 否」两个手柄、出边带标签与颜色），点节点/连线在右侧配置面板编辑参数（kb / ont / tool / llm 可设「失败重试次数 0~3」；条件节点支持多规则卡片：添加条件 / 删除条件，2 条及以上显示 AND 全部满足 / OR 任一满足 组合方式，旧版单条件配置加载时自动迁移为一条规则），面板下方列出「可引用变量」chips 点击复制；选中节点/连线后 `Delete` 键已禁用，用面板内「删除节点 / 删除连线」；未保存修改用序列化快照对比（只点击选中不会误报 dirty）；试运行弹窗未保存先自动保存，展示状态 / 耗时 / tokens / 输出文本与可展开的节点执行明细（`SKIPPED` 置灰、`ERROR` 标红，重试过的节点显示「重试 n 次」徽标）；发布前自动保存并校验，发布后弹出 API 调用说明（开放接口地址、API Key 复制、请求体 / 响应示例、curl 示例；地址按当前访问地址生成，第三方调用时替换为后端实际地址），支持重置 Key；运行记录抽屉可查看历史运行（来源 页面 / API / 智能体）与只读节点明细；新建工作流默认自动放置 `start` 与 `out_1` 两个节点；只读用户（只有 `workflow:view`）看不到保存/发布/删除等写按钮，仍可查看、试运行与看运行记录

- **运行追踪** `/observe`：Hero（总量 / 失败 / 近 24h / 平均耗时 chips）+ 场景筛选 / 条数 / 刷新 / 清理过期（需 `eval:edit`）；请求列表（时间 / 场景 / 问题 / 状态 / 阶段数 / 耗时 / tokens / 用户），点击行开详情抽屉——摘要卡、问题与回答预览、错误、阶段瀑布图（按 `start_ms` 偏移与耗时画条，按 kind 分色，失败标红）与可折叠的 span 明细 JSON。
- **效果评测** `/eval`：Hero（评测集 / 用例 / 运行 chips）+ 新建评测集；左栏评测集列表（场景胶囊、TopK、编辑 / 运行 / 删除），右栏当前用例表；新建/编辑弹窗可一次录入多条用例（问题 / 参考答案 / 关键词 / 期望切片 id）；运行记录表（关键词覆盖 / 引用有效 / 召回@K / 平均耗时 / tokens），点击开详情抽屉（6 张指标卡 + 逐条结果，展开看回答 / 参考答案 / 追踪 id），运行中每 1.5s 自动轮询直至完成。

## 路线

| 阶段 | 内容 | 状态 |
|---|---|---|
| M0 | 本体管理：域 / 对象类型 / 关系类型 / 实例 / 边 + 图可视化 + 数据源 SQL 映射同步（前端抽屉 + 源端删除清理）+ 审查指标规则（阈值判定异常 + 自动生成异常实例/关系 + 同步后自动重跑） | ✅ |
| M0.5 | 组织 / 用户 / 角色 / 权限点（RBAC）+ 数据范围 | ✅ |
| M1 | 知识库 / RAG：文档解析、结构感知切片、BM25 检索（停用词 / 同义词可配）、本地 Docker 向量服务（`bge-small-zh-v1.5` 512 维）+ 向量召回 + BM25/向量混合检索（0.55/0.45，回退 BM25）+ 交叉编码重排（`bge-reranker-base`，失败自动回退融合排序）+ 单轮查询改写（默认对话模型生成 1~2 条检索词，多路召回合并且去重，失败降级为原问题）、对话模型页面配置、RAG 问答（流式输出 + 引用校验） | ✅ |
| M2 | 智能体：提示词 + 知识库 + 本体联合召回（支持多本体域绑定合并检索）+ 多轮会话 + 历史消息/引用快照 + SSE 流式输出（过程状态 / 增量文本 / 工具调用轮次） | ✅ |
| M3 | 工具：内置工具（知识库检索 / 本体检索）+ HTTP 工具配置（请求头加密 / SSRF 防护）+ 测试调用 + 调用日志 + 智能体 function calling（自动 / 人工引用）+ MCP 服务接入（Streamable HTTP 客户端：测试连接 / 同步工具 / 认证密文存储） | ✅ |
| M4 | 工作流：DAG 画布编排（开始 / 知识库检索 / 本体检索 / 工具 / LLM / 条件分支 / 输出）+ 变量模板 + 分支跳过与失败终止 + 试运行 / 运行记录 + 发布与开放 API（`X-API-Key`）；二期：节点失败重试、多条件组合（AND / OR）、撤销重做、导入导出 JSON、自动布局、工作流型智能体（循环 / 并行容器节点：P0 后端 + P1 画布节点 / 子画布 / 明细树；P2 容器内审批断点续跑 + 画布节点复制粘贴） | ✅ |
| M5 | 可观测：运行追踪（trace / span、瀑布时间线）+ 效果评测（评测集 / 异步批量运行 / 关键词覆盖 / 引用有效率 / 召回@K / 延迟 / token） | ✅ |
| Graph × Agent | 图谱异常 / 实例一键解读：详情面板「让智能体解读这条异常 / 问智能体」→ 抽屉以 `seed={domainId, instanceId, scene}` 调用智能体，后端种子邻域确定性召回（4 跳 BFS + 类型优先级 + 每类型上限 3 + 制度作叶子）、流式输出 / 停止 / 重试 / 多轮追问、运行追踪记录 SEED 召回；预置只读「异常解读助手」；**回答末尾「采纳为修复建议」**→ 推导数据修复项生成 `DATA_FIX` 变更草稿（可编辑 / 保存 / 丢弃 / 提交审批），通过后应用属性修复并重跑审查规则（异常消失、不产生版本） | ✅ |
| P3 | 编排进阶：**subflow 子工作流节点**（调用已发布工作流、嵌套 ≤2 / 防递归、输入映射、超时、子流程明细树）+ **智能体作为工具**（`tool_def.type=AGENT`、防递归调用栈、父对话可见调用明细）+ **长对话会话摘要**（`conversation.summary` + 最近 N 轮、增量压缩、失败降级） | ✅ |
| P4 | **提示词管理与 Skill 打包**：`ai_prompt` / `ai_prompt_version` 模板 CRUD + `{{变量}}` 提取与渲染预览 + 内容变更自动升版本 / 版本历史 / 回滚生成新版本 + Skill 包导出（`skill.json` + `SKILL.md`）与导入（zip / json / md，编码冲突自动重命名，自动规范化非法编码）；前端「提示词」菜单 + 智能体编辑弹窗「从提示词库选择」模板 | ✅ |

## 已知限制（演示级取舍，后续可补）

- **P3 编排进阶限制**：`subflow` 目标必须已发布、嵌套最多 2 层（第三层拒绝），调用链栈是 `InheritableThreadLocal`（跨线程池子线程可继承，但容器内并行分支再开新线程不保证）；超时只中断父节点的等待，目标 run 可能已落库；输入映射仅字符串模板渲染，不传复杂对象；目标工作流内含人工审批节点的跨流程暂停 / 续跑未打通（未单独验收）。`AGENT` 工具调用链栈为线程内 `ThreadLocal`，递归防护基于「已在链中的智能体 id」+ 最多 3 层，父智能体本身不压栈（A→B→A 在第 3 层被拒）；子智能体只回传回答文本，其引用 / 本体依据 / 内部工具明细不回传父对话。**会话摘要**为全局配置（不区分智能体 / 会话），每积累 `keepRounds` 轮较早消息多一次默认模型调用（有 token 成本），摘要只保留文本要点、不含引用与本体快照；生成失败 / 超时降级为最近 6 条历史，摘要内容由模型生成不保证零遗漏。

- **P4 提示词 / Skill 限制**：提示词模板与版本仅平台内保存，智能体 / 工作流 / 评测等**尚未在运行时自动按模板 id 解析**（目前用于复制模板到智能体系统提示词与渲染预览；`scene` 只是分类标签）；变量只做 `{{name}}` 文本替换，不支持默认值 / 条件 / 循环 / 嵌套表达式；`render` 未提供值的变量保留占位符并只在 `missing` 列出；版本快照不存变量解析结果与操作 diff（只存内容 + 变更说明 + 操作人），回滚 = 生成新版本而非指针移动；内容变更才升版本（仅改元数据不升）。Skill 包为自定义格式（`format=ai-platform-skill`，`formatVersion=1`），非标准 MCP / Agent Skill 规范；zip 解压有 64 条目 / 单条 1MB / 总量 2MB 上限，不解析附件；导入只恢复模板本身（不导入版本历史），编码冲突自动加 `_2/_3…`（≤999）且不覆盖已有模板；导出不含租户级敏感配置；模板数据范围暂按全局（`org_id` 字段预留未启用过滤），`prompt:edit` 授 ADMIN / MODELER / ORG_ADMIN，VIEWER 默认无；不存在审计日志与回收站。

- **M5 追踪 / 评测限制**：追踪为应用层手动埋点（仅覆盖智能体 / RAG 问答 / 工作流三条链路，未覆盖知识库上传、工具测试等旁路），span 明细截断 2000 字、问题与答案预览截断 500 字，不记录模型完整提示词与工具完整返回；无采样率配置（全量落库），过期需手动清理（默认保留 30 天，无定时自动清理）；评测指标为规则计算（关键词字面命中、引用编号校验、切片 id 命中），**不做语义相似度 / LLM-as-judge**，关键词覆盖率依赖用例标注质量；评测按真实模型调用执行会产生 token 费用与会话记录，异步运行复用 SSE 线程池（并发受 `app.stream.pool-size` 限制），无运行队列 / 失败重试 / 取消机制。

- 数据权限（data_scope）已覆盖**用户管理**、**知识库**（`kb_base.org_id`）、**智能体**（`agent.org_id`）、**工具**（`tool_def.org_id`，内置工具 `org_id=0` 全局可见，创建人始终可见）与**工作流**（`workflow_def.org_id`，创建人始终可见）；本体域暂无 `org_id`，多组织场景下本体召回暂不按组织隔离。
- 本体数据源映射（A 方案）目前只支持 MySQL、只做手动/接口触发同步（未设定时任务）；「清理源端已删除数据」需映射勾选 `cleanupMissing` 才生效，且只清理本映射写入的同步记录（手工数据不动）；源端修改/删除仍依赖手动点同步。
- M1 检索已升级为 **BM25 + 向量混合召回**：本地 Docker 向量服务（`Xenova/bge-small-zh-v1.5` 量化，512 维，`embedding-service/`），Bigram BM25 与余弦相似度按 0.55/0.45 加权融合（候选内 BM25 归一化），再对融合前 12 条候选做 `bge-reranker-base` 交叉编码精排（失败/超时自动回退融合排序，`rerankNote` 提示）；向量存 `kb_chunk.embedding`（float32 BLOB），余弦在应用层暴力计算，**无 ANN 索引 / 无独立向量库**，切片量上万后查询会变慢，届时需引入向量数据库；**重排为 CPU 推理**（12 条约 1.5~2s、返回结果随 query 长度与切片长度浮动），`RERANK_ENABLED=false` 可关闭恢复纯融合排序；**查询改写**已接单轮版（默认对话模型，每次检索多 1 次模型调用，实测约 +0.5~1.1s，`QUERY_REWRITE_ENABLED=false` 关闭；不做多轮指代消解，小语料上因重排已能救回，TopK 提升需在更大知识库复核）；知识库页「调试面板」只对检索测试请求生效（权重 / 候选 / 开关单次覆盖，不改全局配置，也不影响 RAG 问答 / 智能体 / 工作流），阶段耗时为毫秒级粗计时（含模型 / 向量服务网络等待），用于排查而非精确基准；向量模型或维度变更后需点知识库页「重建向量」（`embedding_model` 不匹配的切片视为未向量化，`missingChunks` 会提示）；向量服务不可用时自动回退 BM25 且不影响文档上传，恢复后重启后端自动补齐或手动重建。RAG 引用校验只检查编号是否在范围内、是否标注，**不能保证引用片段语义上真的支撑该句**，仍需人工核对。
- **流式输出（M1/M2）**：`POST /api/knowledge/qa/stream` 与 `POST /api/agents/chat/stream` 为 SSE（`/api/agents/chat`、`/api/knowledge/qa` 非流式保留）；前端 `api/stream.js` 用 `fetch` + `ReadableStream` 解析（支持 Bearer 与 401 自动刷新重试一次、`AbortController` 超时 180s），不依赖 `EventSource`；`AiClient.chatStream` 解析 OpenAI 兼容 SSE（`stream_options.include_usage`，不兼容时自动去掉重试），流式下工具调用按 `delta.tool_calls` index 合并完整后该轮结束才执行，**工具调用参数与多轮工具链不是逐 token 透传**（轮次之间以 `status` 事件提示）；工作流型智能体为整段一次 `delta`（内部仍为同步跑完工作流）；**未做**客户端取消/断点续传、流式中途落库草稿与 token 级引用校验（引用校验在流结束时一次性完成）。
- 对话模型：RAG 问答只带当前问题的 TopK 切片，未做多轮上下文记忆；**M2 智能体**带最近 3 轮历史，但会话按「用户 + 智能体」隔离、未做摘要压缩；单次调用超时 90s（SSE 连接 180s）；`ai_model.api_key` 明文存库、接口只返回脱敏值，部署时请限制数据库访问并勿把真实 Key 提交到仓库。
- **本体 3D 图谱限制**：纯 Canvas 自绘（未引入 three.js），按当前演示规模（约 60 实例 / 65 边）调优；节点数上千时力导向与逐帧绘制会变慢、标签重叠明显，可借助类型图例筛选、缩小 / 隐藏标签或后续换 WebGL；移动端仅支持基础拖拽 / 缩放，未做双指手势；`@antv/g6` 仅保留在依赖里，本体页已不再使用。
- **M3 工具限制**：① MCP 客户端仅支持 Streamable HTTP，不支持 stdio（本地命令行 MCP 需自行用 `mcp-proxy` 等转成 HTTP 端点）与旧版 HTTP+SSE；每次 `tools/call` 都新建会话（不做会话复用 / 工具列表缓存，远端 `tools/list` 变化需手动「同步工具」）；同步上限 200 个工具 / 10 页、每个工具最多 40 个参数；图标 / 图片等非文本内容以占位文本拼接；② HTTP 工具与 MCP 端点均已做内网 / 回环地址封禁（保存静态校验 + 请求前 DNS 校验）与请求头 AES-GCM 加密存储；仍存在 DNS Rebinding 理论窗口（未固定连接 IP），加密密钥与数据源密码共用 `ONT_SYNC_SECRET`（无按工具独立密钥 / 无轮换，密钥变更后旧密文需重新填写），域名白名单需重启生效；③ 模型是否调用工具取决于说明与提示词，可能不调用或传参不准（失败会回填给模型）；④ 工具调用上限 3 轮 / 8 次、结果截断 4000 字；⑤ `VIEWER` 默认无 `tool:view`，需要查看工具页时在「角色权限」勾选；⑥ **人工引用**依赖兼容网关对 `tool_choice` 指定函数名 / `required` 的支持（已用 DeepSeek 实测单工具强制调用）；若模型仍不调用则退化为直接作答并在后端日志告警；人工引用模式只作用于当前轮、单轮最多选 5 个工具，接口传未绑定 / 停用工具或非法 `toolMode` 返回 400；`AUTO` 模式下请求里的 `toolIds` 被忽略。
- **M4 工作流限制**：① 顶层仍是严格 DAG（连线不能回指上游），循环 / 并行通过容器节点内部子流程实现：`loop` / `parallel` 子流程不含 start、最多嵌套 2 层、可放 approval（暂停 / 通过续跑 / 驳回终止，重放靠叶子节点记忆不重复调模型）；前端画布已支持 loop / parallel 节点、配置面板、子画布下钻与运行明细递归树（P1，2026-12-21），子画布内撤销 / 重做作用于整张工作流并回到主流程；重试为单节点串行重试（`retryCount` 0~3，固定 50/100/200ms 等待，不区分错误类型），容器节点重试会重跑整个容器；并行分支共享进程内线程池（core 8 / max 16 / queue 64），超时后阻塞中的模型 / HTTP 调用不会被打断（仅不再等待并标记结果），模型调用受单次运行 100 次上限约束；② 条件节点支持多条件组合（最多 10 条，AND / OR 整体组合，不支持分组嵌套、括号或表达式）；③ 单次运行同步执行、非流式，节点数 ≤60、连线 ≤120，`tool` 节点只跑一次不参与 function calling 循环；④ 开放 API 仅凭 `X-API-Key` 明文存库，无过期 / 限流 / IP 白名单 / 调用配额，Key 轮换需手动「重置 Key」；开放 API 以创建人身份执行，若创建人被停用或移出组织需重新指定；⑤ 撤销重做基于画布整图快照（最多 60 步，配置输入 400ms 合并为一步，节点拖拽逐步入栈），导入导出仅覆盖画布图（不含工作流编码 / 状态 / API Key），画布支持选中节点 Ctrl+C / Ctrl+V 复制粘贴（新 id、配置深拷贝、容器自引用变量重写、偏移 48px；开始节点不可复制）；节点删除只能用配置面板按钮（禁用键盘 Delete 防误删），自动布局按最长路径分层，对含环图仅提示并尽力排列；⑥ 工作流型智能体（`agent.workflow_id`）仅单轮同步执行，每次对话保存一条 user / assistant 消息（`model="workflow"`），不返回引用 / 工具调用明细、不参与多轮历史传入（历史仅作会话展示），工作流修改后对话立即生效（无需重新绑定）；⑦ 变量模板只在保存的图上按 `节点id.字段` 解析，节点改名后需手工修模板；运行记录/节点明细按次存 `workflow_run`，尚无自动清理策略。
- 本体召回是「关键词打分 + 种子实体沿边扩展」，不是语义检索：追问需依赖前几轮用户提问里出现完整实体名（如「它的等级和责任人是什么」）；未提实体名且前文也没有实体名时可能召回不到；同域规则/事件类问题建议点名实体或制度名称。
- **图谱种子解读限制**：种子邻域为固定口径（4 跳、每类型上限 3、`max(ontTopK,12)` 条、总上限 20、按类型优先级扩展），不做语义相关性排序，也不查图数据库（直接读 MySQL 实例/边表）；解读本身只读，修复需经「采纳为修复建议」生成变更草稿并人工审批，不自动改图；预置智能体与图谱入口按名称「异常解读助手」绑定（改名/删除后入口提示未找到）；读取智能体列表需 `agent:view` 权限。
- **数据修复限制**：修复项按 `review_rule` 推导——数值单字段取合规边界（`GT/LT` 取阈值、`GTE/LTE` 退一步、`EQ/BETWEEN` 取区间外），文本取配置 `fixValue`，跨字段在同一实例 A/B 两属性间对齐（严格不等式再退一步）；不做语义理解、单位换算或批量修复；无法推导（非异常 / 无来源规则 / 规则停用 / 无有效配置 / 属性缺失）直接拒绝；同一异常同时仅一个草稿或待审批单；通过后按冻结的 `fix_json` 批量更新实例属性并重跑相关规则，不生成版本、不走回滚；驳回 / 撤回不影响数据，但规则重跑会清理已消失命中对应的异常实例及边。「一键重提」不重新推导目标值，只克隆冻结修复内容；若当前值已等于冻结修复值则拒绝，需重新采纳；批量解读一次最多 20 条异常，只读、不进入修复流程。
- 智能体最多绑定 5 个本体域，多域合并检索按域均分 `ontTopK` 预算（每域至少 1 条），不按问题自动分配权重；`ont_search` 工具同理按域分配 `limit`；工具仍需在智能体上统一绑定，暂不支持「工具挂域 / 选域自动带工具」。
- 文档上限 10MB；PDF 只解析文本层（扫描件会明确报错，需 OCR）；docx 不解析图片、合并单元格按普通单元格展开；切片上限见 `StructureChunker`（正文 500 字 / 表格 1200 字）。源文件存 MinIO 仅单节点本地（无多副本 / 纠删码 / 生命周期清理），启用功能前上传的历史文档与 MinIO 不可用时上传的文档没有源文件（不可下载，仅解析文本与切片）；下载经后端内存整包读取（≤10MB 文件无压力，更大文件需改流式）；MinIO 默认账号密码写在 `application.yml`，部署前用环境变量 `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` 覆盖，控制台 9001 与 API 9000 不要暴露公网。
- MySQL 事务内同步 Neo4j，极端情况下两边可能不一致 → 用「重建图索引」对账；后续可改成事务提交后异步同步 + 失败重试。
- 图查询是全量加载后前端布局，适合演示规模（几十~几百节点）；再大需要按类型过滤/增量加载。
- Neo4j 容器未挂数据卷，删容器数据即丢（MySQL 是权威，重建索引可恢复）。
- JWT 密钥有本地默认值，部署前务必用 `JWT_SECRET` 环境变量覆盖；已做登录失败临时锁定（默认 5 次 / 15 分钟）与 refresh token 轮换续期（默认 7 天），但未做密码复杂度策略、验证码、全局踢下线与 token 版本号（改密后旧 token 仍有效至过期）；登录失败计数 / 黑名单在 Redis 不可用时放行；多标签页并发使用同一 refresh token 时只有一个标签页刷新成功，其余标签页需重新登录。
