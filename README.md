# AI Platform · Windows x64 演示版

## 启动

1. 安装并打开 [Docker Desktop](https://docs.docker.com/desktop/setup/install/windows-install/)，使用 Linux 容器模式。Windows 需要支持虚拟化，使用 WSL 2 时可参考 [微软说明](https://learn.microsoft.com/zh-cn/windows/wsl/install)。已有可用的 Docker Desktop 和 Compose v2 即可跳过安装。
2. 克隆此仓库，或在 GitHub 选择 Code → Download ZIP，把整个 ZIP 解压到本地短路径，例如 D:\AI。首次启动默认联网下载四个镜像。如果手头有配套的 images.tar，把它放入解压目录下的 runtime 文件夹即可离线加载。电脑上不用另装 Java、Node.js 或数据库。
3. 双击 Start.cmd。等待窗口显示“平台已就绪”，浏览器会打开 http://127.0.0.1:18573/ai-platform/ 。账号为 admin，初始密码由本机生成，显示在启动窗口，也可查看同目录 .env 文件的 DEMO_LOGIN。一旦修改账号密码，以新密码为准。
4. 关闭命令窗口后服务仍在运行。双击 Stop.cmd 停止并保留数据，下次双击 Start.cmd。Status.cmd 查看状态和近期日志。若启动失败，把日志中不含敏感信息的错误发给 AI 即可。

## 建议演示顺序

- 本体管理 → 采购管理 → 实例图。内置采购模型含 77 个实例、157 条边。打开“其他本体域”可查看数据库中的三个域。
- 技能库 → 穿透式监管检查、自主探索分析。智能体 → 智能体工作台 → 检查并探索规律 → 发送。样例会显示 4 项命中、2 份首次付足后又付款的订单。
- 提示词 → 查看 5 个模板及版本。智能体 → 新建 → 普通对话 / 工作流 → 从提示词库选择，可查看变量替换效果。

## 给接手开发的人

- 启动时生成独立口令。交付副本已移除上游账号的原始初始密码。自行对空库开发时请设置 DEMO_LOGIN。用户数据与口令不随 Git 同步。

- source 目录包含合并后的全部项目源文件和测试，工程在 source/代码/ai-platform。当前用预编译的 app/platform.jar 和 app/web/ai-platform，修改源码后需要重新构建并替换对应产物。保留 index.html 中 restore.js 的引用可继续恢复书签。
- compose.yaml 声明五个服务。Neo4j 社区版镜像也提供后端使用的 Java 21。app/start.sh 和 Prepare.java 负责副本首次初始化。Prepare.class 随包附带。需要重新编译 Prepare.java 时，使用 JDK 17 或更新版本，从应用 JAR 解出 BOOT-INF/classes 和 BOOT-INF/lib 作为类路径。
- data/01-platform.sql 是 2026-12-31 本地 ai_platform 和 contract_db 的导出，共 47 张表。data/graph.cypher 来自同一套 Neo4j，共 30 个节点和 28 条关系。自动导入只针对新演示卷。请勿在已有数据库手动执行导入脚本。
- data/browser.json 保存 Chrome 本机 admin 的 12 个页面书签。新浏览器首次打开会恢复这些书签，不覆盖已有偏好。原站点没有另外保存的本体编辑、技能草稿和任务历史。默认本体与技能来自前端内置样例。后续浏览器修改按站点和账号保存在当前浏览器。
- 仅包含本机演示环境。未复制远程站点、登录态、原账号密码、原数据源凭证、模型密钥或 Redis 登录失效缓存。原账号角色记录保留，默认只提供 admin 登录。模型、向量检索、外部工具、真实审批等未接入，采购工作台沿用本地样例逻辑。
- 运行后保留 .env 和 Docker 数据卷。不要转发生成的 .env。若 18573 被占用，修改 .env 的 DEMO_PORT 后重新启动。浏览器存档会随端口隔离。如需交给朋友或上传私有 Git，只分享未运行的原包。源码和演示数据请勿公开发布。
