# 个性化资源生成与学习多智能体系统

基于 **多智能体 + 大模型** 的个性化学习平台。通过对话式画像、多智能体资源生成、个性化学习路径规划、智能辅导与效果评估，为学生提供全方位的学习支持。

## 功能模块

| 模块 | 说明 | 状态 |
|------|------|------|
| 对话式学习画像 | 自然语言抽取 ≥6 个维度的动态学生画像，随学随新 | 骨架 |
| 多智能体资源生成 | 文档 / 思维导图 / 题库 / 拓展阅读 / 视频脚本 / 代码案例 6 类 Agent 协作生成 | 骨架 |
| 个性化学习路径 | 基于知识图谱拓扑排序 + 画像匹配资源推荐 | 骨架 |
| 智能辅导 | 概念 / 计算 / 代码三类问题的多模态解答 | 骨架 |
| 学习效果评估 | 周评估 + 画像回写 + 路径动态调整 | 骨架 |
| **RBAC3 身份认证与权限管理** | 4 种登录方式、图形验证码、注册/找回密码、角色继承、SSD/DSD 约束、审计 | 可用 |
| **业务数据大屏（管理员）** | 学生 / 资源 / 画像 / 题库 / 评估 / 路径 / 聊天 / 任务的真实数据聚合，仅 `system:ops` 权限可见 | 可用 |
| **安全运维大屏（管理员）** | 前端 `/ops`，管理员专属；RabbitMQ 队列调度、Redis 令牌桶、登录失败与锁定、最近安全审计，实时 SSE 更新 | 可用 |
| 实时聊天 | 课程群 / 私聊、WebSocket 实时收发、离线补拉、未读与多端同步 | MVP 可用 |
| **动态菜单** | 菜单树存储在 `sys_menu`，MyBatis-Plus 维护，按用户权限动态渲染侧边栏 | 可用 |
| **数据字典** | `sys_dict_type` / `sys_dict_item` 维护资源类型、难度、状态等枚举，管理端可增删改 | 可用 |
| **Elasticsearch 资源检索** | 资源写入后同步索引到 ES，中文 cjk 分词、筛选、排序与分页；ES 不可用时自动降级到内存倒排索引 | 可用 |
| **网关限流** | `gateway` 独立服务（8088），Spring Cloud Gateway + Redis 令牌桶，支持按用户/IP 限流 | 可用 |
| **Nginx 负载均衡** | 前端 Nginx 配置 `upstream learning_backend`，双后端实例 + `ip_hash` 会话粘滞 | 可用 |

## RBAC3 权限模块预览

登录页支持账号密码 / 邮箱验证码 / 短信验证码 / 统一身份认证四种方式；权限中心覆盖用户、角色继承、权限点、SSD/DSD 约束与审计日志。

![登录页](docs/screenshots/rbac/01-login.png)

![权限中心](docs/screenshots/rbac/02-users.png)

详细设计与演示账号见 [RBAC3 设计](docs/rbac3-design.md)。

## 管理员数据大屏

系统内置两块管理员专属大屏，侧边栏「数据大屏」仅对拥有 `system:ops` 权限的账号显示：

| 页面 | 路由 | 内容 |
|------|------|------|
| 业务数据大屏 | `/business-dashboard` | 学生总数、资源总数、今日新增、学习事件、聊天活跃、画像 / 题库 / 评估 / 路径、资源类型分布、近 7 日趋势、最近生成资源 |
| 安全运维大屏 | `/ops` | 生成任务队列积压与速率、任务成功率、Redis 令牌桶、账号锁定 / 登录失败 / 审计事件与最近安全审计 |

两块大屏都放在前端管理员菜单的「数据大屏」下，仅拥有 `system:ops` 权限的管理员可见；学生等普通角色直接访问 URL 或调用接口都会被拒绝。数据通过 SSE 实时推送：业务大屏约 5 秒刷新一次，安全运维大屏约 10 秒刷新一次；断流时保留 30/60 秒兜底刷新并自动重连。

## 技术栈

- 后端：Java 21 + Spring Boot 3.3 + Spring Security（JWT / Method Security）+ Spring AI + Spring Data JPA + **MyBatis-Plus** + Qdrant + Neo4j + **Elasticsearch** + Redis + RabbitMQ
- 前端：Vue3 + Vite + Pinia + Element Plus + WebSocket（进度推送 + 实时聊天）
- 网关：Spring Cloud Gateway + Redis 令牌桶限流（端口 8088）
- 基础设施：MySQL 8.0 / Redis / RabbitMQ / Neo4j / Qdrant / Elasticsearch / RustFS / tusd（docker-compose 一键启动）
- 部署：多阶段 Dockerfile + Nginx upstream 双后端负载均衡 + 可导出离线镜像 tar + 一键 `load-and-up` 脚本

## 快速开始

### 环境要求（JDK 固定 21）

| 项 | 要求 | 说明 |
|----|------|------|
| JDK | **21（必须）** | 虚拟线程是正式特性；且 Lombok 1.18.34 只支持到 21，在 JDK 22+ 上注解处理阶段会直接崩 |
| Maven | 3.9+ | |
| Node | 20+ | 仅前端 |

JDK 版本由构建自身把关，不靠自觉：

- 两个 `pom.xml` 都写了 `java.version` / `maven.compiler.release` = 21；
- `maven-enforcer-plugin` 的 `requireJavaVersion [21,22)` 在 `validate` 阶段先跑，
  用错 JDK 时输出的是「本项目必须用 JDK 21 构建（当前 Maven 运行在 24+36-3646 上）」这种可操作提示，
  而不是 Lombok 的异常堆栈；
- `backend/run.bat`（`run.ps1`）与 `backend/run.sh` 会自己找 JDK 21
  （依次看 `JAVA_HOME_21_X64`、`JAVA_HOME`、`C:\Program Files\Eclipse Adoptium\jdk-21*`、
  `~/.jdks/*21*`、`/usr/lib/jvm/*21*` 等），命中即注入 `JAVA_HOME`/`PATH`，
  找不到则直接报错退出。所以本机默认 `JAVA_HOME` 指向 JDK 24 也不影响脚本启动。

手工执行 `mvn` 时需要自己把 `JAVA_HOME` 指向 JDK 21（脚本以外的命令行 Maven 读的就是它）：

```bat
:: Windows
set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot
```

```bash
# macOS / Linux
export JAVA_HOME=/path/to/jdk-21
```

### 准备 MySQL

本地运行需要 MySQL 8.0，默认连接信息：

```text
地址：localhost:3306
数据库：learning
用户名：learning
密码：learning123
```

首次使用可执行：

```sql
CREATE DATABASE learning DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER 'learning'@'%' IDENTIFIED BY 'learning123';
GRANT ALL PRIVILEGES ON learning.* TO 'learning'@'%';
FLUSH PRIVILEGES;
```

也可以直接用 Docker 启动 MySQL：

```bash
docker compose -f docker/docker-compose.yml up -d mysql
```

应用启动时会通过 **Flyway** 执行 `backend/src/main/resources/db/migration/` 下的 V1–V8 迁移脚本自动建表；JPA 的 `ddl-auto` 已设为 `none`，不再由 Hibernate 生成 DDL。

### 一键启动聊天演示（需本地 MySQL）

双击项目根目录的 `start-chat.bat`。脚本会：

1. 启动后端 `demo` profile（MySQL，端口 8080）
2. 启动 Vite 前端（端口 5173）
3. 自动打开 `http://localhost:5173/im`

> `http://localhost:8080` 是 API 服务，不是聊天页面；聊天页面必须访问 **5173** 端口。首次启动等待约 15 秒，若浏览器打开过早刷新即可。

如果已经用 `run.bat` 启动了后端和 Docker，但日志提示 `node not found - skip frontend`，单独运行：

```bat
cd E:\软件工程搭建\软件工程
start-frontend.bat
```

然后打开 `http://localhost:5173/im`。

### 方式一：一键启动脚本

```bash
# 全部启动：基础设施 + 后端 + 前端（各开一个窗口）
start-all.bat

# 只启动基础设施，后端自己在 IDEA 里跑（推荐开发时用，避免 8080 被脚本占用）
start-infra.bat
```

> 这两个脚本会拉起 **mysql / redis / rabbitmq / kafka / neo4j / qdrant / elasticsearch / rustfs / tusd** 容器，
> 并用端口探测等待就绪（不再靠固定 sleep）。`start-all.bat` 还会额外启动后端、前端和网关（8088）。
> `rustfs` 与 `tusd` 是文件上传的必需项，漏掉会出现「小文件能传、大文件传一半失败」，
> 且后端日志里查不到任何 tus 记录 —— 因为 tus 由浏览器直连 tusd，不经过后端。
>
> **端口冲突**：若本机 6379 已被其他程序占用（例如禅道自带的 Redis），
> 用 `REDIS_HOST_PORT=6380 docker compose -f docker/docker-compose.yml up -d redis` 换端口，
> 启动后端时再设置 `SPRING_DATA_REDIS_PORT=6380` 对齐。

### 方式二：手动启动

```bash
# 1. 启动基础设施（注意包含 elasticsearch、rustfs 与 tusd）
docker compose -f docker/docker-compose.yml up -d mysql redis rabbitmq kafka neo4j qdrant elasticsearch rustfs tusd

# 2. 配置环境变量
export OPENAI_API_KEY=sk-xxxx   # 你的 OpenAI 或兼容 API Key

# 本机 MySQL：默认连接 localhost:3306/learning，首次启动自动建库
# root 有密码时必须设置（Windows 用 set MYSQL_PASSWORD=...）
export MYSQL_USERNAME=root
export MYSQL_PASSWORD=你的MySQL密码
# 可选：export MYSQL_HOST=localhost MYSQL_PORT=3306 MYSQL_DATABASE=learning

# 3. 启动后端（需 JDK 21 + Maven 3.9+）
cd backend
# Windows
run.bat
# macOS / Linux
# chmod +x run.sh && ./run.sh

# 4. 启动前端（需 Node 20+）
cd frontend
npm install
npm run dev
```

访问 `http://localhost:5173`，左侧进入 **班级聊天**（`/im`）。聊天账号与当前登录的 RBAC 账号一一绑定：每个账号在 `auth_user.student_id` 上对应唯一的学生档案，首次启动会为尚未绑定的账号补齐聊天身份，并把他们加入示例群聊。登录后不再提供切换聊天账号或切换角色的入口；要换账号，请先退出登录，再用另一个账号登录。

### 本地聊天演示（MySQL）

只想先看聊天功能时，不需要启动 Redis 等基础设施，但需要本地 MySQL：

```bat
:: Windows
cd backend
run-demo.bat
```

```bash
# macOS / Linux
chmod +x backend/run-demo.sh
backend/run-demo.sh
```

再按上面的方式启动前端，打开 `http://localhost:5173/im`。演示数据保存在 MySQL 的 `learning` 库中，重启后仍保留。

> 如果 `mvn spring-boot:run` 报 `ClassNotFoundException: com.example.learning.LearningApplication`，请改用 `run-demo` 脚本。项目路径含中文时，Spring Boot Maven Plugin 的 `@argfile` 可能丢失 `target/classes`；脚本已改为直接读取 UTF-8 classpath 后用 `java -cp` 启动。

### 方式三：RBAC3 独立演示（MySQL，无需 Redis/Neo4j/RabbitMQ）

```bash
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=rbac-demo
```

该 profile 使用 **MySQL 8.0** 的 `learning` 库，并排除 Neo4j 自动配置；
Redis 与 RabbitMQ 仍需可用——限流、任务状态、资源生成消费者等组件硬依赖
`StringRedisTemplate` / `RabbitTemplate`，排除自动配置会直接启动失败。
自建角色、用户和约束在后端重启后仍会保留。需要重置时，停止后端后执行
`DROP DATABASE learning;` 再启动即可重新建库并写入种子数据。
登录与权限中心接口可直接使用（主应用其余接口仍可能需要完整基础设施）。

另开终端启动前端，并把代理指向 8081：

```bash
cd frontend
npm install
# Windows PowerShell
$env:VITE_API_TARGET="http://localhost:8081"
npm run dev
# Linux/macOS: VITE_API_TARGET=http://localhost:8081 npm run dev
```

首次启动由 Flyway 建表并写入演示账号。内置角色只保留 **学生、系统管理员、安全审计员** 三个，
教师/审核员/发布员等业务角色请登录 `admin / Admin@12345` 后在权限中心自行创建。
完整模型见 [RBAC3 设计](docs/rbac3-design.md)。

### Docker 完整部署

```bash
# 答辩前干净重置：会删除演示数据卷；已有需要保留的数据先备份 mysql_data
docker compose -f docker/docker-compose.yml down -v

# 多阶段构建后端/网关镜像，并启动双后端 + Nginx + Elasticsearch + 网关
docker compose -f docker/docker-compose.yml up -d --build

# 前端（Nginx upstream 负载均衡）: http://localhost:80
# 后端实例 1: http://localhost:8080
# 后端实例 2: 仅容器内 backend2:8080，由 Nginx 转发
# 网关限流入口: http://localhost:8088
# 验证限流：并发请求 50 次，桶容量 20，预期 20×200 + 30×429
# 离线部署：在可联网机器导出镜像，在目标机器加载
docker save -o offline/learning-system-images.tar $(docker compose -f docker/docker-compose.yml config --images | sort -u)
docker load -i offline/learning-system-images.tar
```

> 部署必须注入 `OPENAI_API_KEY`；Spring AI 启动时会校验，空值会导致后端启动失败（不要把真实 Key 提交到仓库）。
>
> 上传链路需要 `UPLOAD_HOOK_SECRET`；`TUSD_HOOKS_URL` 必须带 `?secret=<同一个值>`。Compose 和
> `docker/.env.example` 已给出一致默认值；如果使用自定义 `docker/.env`，两处必须同步，否则
> `/api/upload/hooks` 返回 401。
>
> 旧版本数据卷的 V6 是菜单迁移，远程新增的 V6/V7 是上传迁移，菜单/字典迁移已顺延到 V8；
> 用旧数据卷直接启动会 Flyway 校验冲突，演示前用上面的 `down -v` 做干净重置。
>
> Nginx `upstream learning_backend` 使用 `ip_hash` 做会话粘滞：验证码、上传会话、
> 聊天历史等仍有进程内状态，先保证单客户端逻辑不中断；不同客户端可分布到两个后端实例。
>
> 后端 Dockerfile 已改为 Maven 多阶段构建，不再要求先手工生成 `target/*.jar`；
> 网关 Dockerfile 同样多阶段构建。离线镜像与 `load-and-up` 一键脚本见
> [部署与负载均衡](docs/deployment-load-balancing.md)。

## 文档索引

| 文档 | 说明 |
|------|------|
| [架构设计](docs/architecture.md) | 系统架构、分层规则、多智能体编排协议、画像规范、路径算法、技术选型 |
| [开发规范](docs/dev-guide.md) | 工程环境、命名规范、编码约定、分层禁止项、Review 清单 |
| [API 接口规范](docs/api-spec.md) | 10 个接口定义、请求/响应示例、WebSocket 进度推送、状态码 |
| [数据字典](docs/data-dictionary.md) | 业务表 + `auth_*` RBAC 表结构、列约束、索引设计、关联关系 |
| [RBAC3 设计](docs/rbac3-design.md) | 认证流程、RBAC0/1/2 模型、SSD/DSD、API、演示账号、作业对照 |
| [Git 协作规范](docs/git-guide.md) | 分支模型、提交规范、PR 规范、工作流示例 |
| [实时聊天接口](docs/im-api.md) | 聊天数据模型、REST API、WebSocket 协议与演示方式 |
| [部署与负载均衡](docs/deployment-load-balancing.md) | 多阶段构建、Nginx upstream、双后端、网关限流、离线镜像 tar、一键离线脚本 |
| [动态菜单与数据字典](docs/dynamic-menu-dictionary.md) | MyBatis-Plus 数据模型、菜单权限过滤、字典接口与前端管理页 |
| [成文标准](docs/成文标准.md) | 五类文档的质量要求与评分对照表 |

## 目录结构

```
learning-agent-system/
├── backend/                             # Spring Boot 后端
│   ├── pom.xml                          # Maven 依赖（Spring AI + JPA + Redis + ...）
│   ├── run.bat / run.ps1 / run.sh       # 编译 + java -cp 启动（规避中文路径 argfile 问题）
│   ├── run-demo.bat / run-demo.ps1 / run-demo.sh  # 一键聊天演示（demo profile，MySQL）
│   └── src/main/
│       ├── java/.../
│       │   ├── agent/                   # ★ 多智能体层（9 个 Agent + Orchestrator）
│       │   │   ├── BaseAgent.java       #   抽象基类：LLM 调用/重试/兜底
│       │   │   ├── Orchestrator.java    #   虚拟线程并行编排核心
│       │   │   ├── Designer/Doc/Mindmap/Quiz/Reading/Script/Coder Agent
│       │   │   ├── ProfileAgent.java    #   画像抽取
│       │   │   ├── TutorAgent.java      #   智能辅导（加分）
│       │   │   └── product/             #   8 个产物 Record（Agent 间传递）
│       │   ├── config/                  # 配置层
│       │   │   ├── LlmConfig.java       #   ChatClient 双模型配置
│       │   │   ├── AsyncConfig.java     #   虚拟线程执行器
│       │   │   ├── PromptLoader.java    #   Prompt 热更新加载器
│       │   │   ├── WebSocketConfig.java #   WebSocket 进度 + IM 端点
│       │   │   ├── ImWebSocketHandler.java # 聊天 WebSocket 协议
│       │   │   └── TaskProgressBroadcaster.java  # 进度广播服务
│       │   ├── controller/              # 9 个 REST Controller
│       │   ├── dto/                     # 请求/响应 Record（含 im 子包）
│       │   ├── entity/                  # 12 个 JPA Entity
│       │   ├── repository/              # 11 个 Spring Data 接口
│       │   ├── service/                 # 10 个 Service（Profile/Path/Resource/Im/...）
│       │   ├── job/                     # 3 个定时任务骨架
│       │   ├── auth/                    # ★ RBAC3 认证与授权模块
│       │   │   ├── config/              #   SecurityConfig / JWT / 初始化
│       │   │   ├── controller/          #   登录、注册、找回密码、管理端
│       │   │   ├── entity/repository/   #   用户/角色/权限/闭包/约束/审计
│       │   │   ├── service/             #   慢哈希、验证码、令牌、RBAC 查询
│       │   │   └── security/            #   PasswordEncoder / JWT / 401/403
│       │   └── common/                  # ApiResult / BizException / 全局异常处理
│       └── resources/
│           ├── application.yml          # 数据库/Redis/Neo4j/Qdrant/Spring AI 配置
│           ├── application-demo.yml     # 聊天演示：MySQL + 自动种子数据
│           ├── application-rbac-demo.yml# RBAC3 独立演示配置（MySQL）
│           ├── db/migration/             # Flyway MySQL 建表/迁移 SQL
│           │   └── V1–V8__*.sql         # 全部表结构
│           └── prompt/                  # 9 个 Prompt 模板（.md，支持热更新）
│
├── frontend/                            # Vue3 + Vite 前端
│   ├── package.json / vite.config.js / index.html
│   └── src/
│       ├── views/                       # Chat / RealtimeChat / Resources / PathMap / Dashboard
│       │   ├── auth/                    # 登录 / 注册 / 找回密码 / SSO 回调
│       │   └── admin/                   # 用户 / 角色 / 权限 / 约束 / 审计
│       ├── components/                  # ProgressBar / MindmapViewer / CodeBlock / QuizCard / PathTimeline / WsProgress
│       ├── stores/                      # Pinia: chat / im / resource / path / assessment / auth
│       ├── api/                         # Axios 封装 + 聊天/认证/RBAC API
│       ├── router/                      # Vue Router 路由 + 登录/权限守卫
│       └── styles/                      # 全局样式
│
├── docker/                              # 基础设施 + 应用部署
│   ├── docker-compose.yml               # 7 个服务（MySQL/Redis/RabbitMQ/Neo4j/Qdrant + 后端/前端）
│   ├── Dockerfile.backend
│   └── Dockerfile.frontend + nginx.conf
│
├── docs/                                # 标准规范与聊天实现文档（9 份）
│   ├── architecture.md                  # 架构设计
│   ├── dev-guide.md                     # 开发规范
│   ├── api-spec.md                      # API 接口规范
│   ├── data-dictionary.md               # 数据字典
│   ├── rbac3-design.md                  # RBAC3 身份认证与权限设计
│   ├── rbac3-branch-push.md             # 分支推送指南
│   ├── git-guide.md                     # Git 协作规范
│   ├── im-api.md                        # 实时聊天接口与协议
│   ├── screenshots/rbac/                # 登录/权限中心截图
│   └── 成文标准.md                       # 文档质量标准
│
├── start-chat.bat                       # 一键启动聊天演示（后端 MySQL + 前端 + 浏览器）
├── start-frontend.bat                   # 只启动前端（自动补 Node.js PATH）
├── run.bat / run.sh                     # 一键启动完整系统
├── README.md
└── .gitignore
```

## 开发验证

```bash
# 后端编译检查（需 JDK 21；用错版本会在 validate 阶段被 enforcer 拦下）
cd backend && mvn -q compile

# 前端编译检查
cd frontend && npm run build

# 运行测试
cd backend && mvn test
```

## 已知待办

| 项目 | 说明 |
|------|------|
| Neo4j 真实图谱 | 替换 KnowledgeGraphService 中的内存示例图 |
| Qdrant 向量入库 | ResourceService.save() 中补充向量编码逻辑 |
| 画像路径写入 | ProfileService.setAtPath() 实现 |
| 数据库迁移 | 已使用 Flyway 管理 MySQL DDL（`db/migration`） |
| Swagger | 集成 springdoc-openapi 自动生成接口文档 |
| 聊天大群扩散 | 当前为单实例 MVP；大群可演进为读扩散 + 在线信号推送 |
| 聊天推送 | 离线厂商推送、图片/文件消息、消息搜索尚未接入 |