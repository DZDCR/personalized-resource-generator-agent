# 数据字典

> 与 `backend/.../entity/*.java` 一一对应。建表/迁移统一由 Flyway 执行
> `backend/src/main/resources/db/migration/V1__init_mysql.sql`；改表结构必须同步本文件 + Entity + 新迁移脚本。

## 通用约定

- 所有表主键 `id BIGINT AUTO_INCREMENT`。
- 时间字段：`created_at DATETIME(6)`（UTC 存储，展示时转本地）。
- 扩展数据：JSON 文本存 `LONGTEXT`，由应用层序列化/反序列化。
- 外键在 Java 侧以逻辑关联（`studentId`）表达，不强制 DB 外键约束（便于分库）。

## 1. students 学生表

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | 自增主键 |
| student_no | varchar(64) | Y | 学号，唯一 |
| name | varchar(64) | N | 姓名 |
| major | varchar(128) | N | 专业 |
| grade | varchar(32) | N | 年级 |
| created_at | datetime(6) | Y | 创建时间 |
| updated_at | datetime(6) | Y | 更新时间 |

## 2. student_profiles 学生画像表（版本化）

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| student_id | bigint | Y | 关联 students.id |
| profile_json | longtext | Y | 画像全文（6+ 维度，见架构-5） |
| version | int | Y | 版本号，每次更新 +1 |
| confidence | numeric | Y | 置信度 0~1 |
| created_at | datetime(6) | Y | |

查询约定：取 `max(version)` 行作为当前画像。

## 3. resources 资源表

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| type | varchar(32) | Y | DOC/MINDMAP/QUIZ/READING/VIDEO_SCRIPT/CODE |
| topic | varchar(128) | Y | 主题 |
| difficulty | varchar(16) | N | easy/medium/hard |
| student_id | bigint | N | 归属学生；NULL 为公共资源 |
| content_json | longtext | Y | 各类 Agent 结构化产物 |
| vector_id | varchar(64) | N | Qdrant 向量 id |
| meta_json | longtext | N | 知识点清单/预估时长等 |
| task_id | varchar(64) | N | 生成任务号（幂等去重） |
| created_at | datetime(6) | Y | |

## 4. learning_paths 学习路径表

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| student_id | bigint | Y | |
| target_topic | varchar(128) | N | 目标知识点 |
| plan_json | longtext | Y | 路径全量（节点数组） |
| plan_version | int | N | 方案版本 |
| status | varchar(32) | N | IN_PROGRESS/COMPLETED/ARCHIVED |
| created_at / updated_at | datetime(6) | Y | |

## 5. path_nodes 路径节点表

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| path_id | bigint | Y | 关联 learning_paths.id |
| order_index | int | N | 顺序号 |
| topic | varchar(128) | N | 知识点 |
| resource_ids | longtext | N | 推荐资源 id 数组 |
| status | varchar(16) | N | LOCKED/AVAILABLE/DONE |
| score | numeric | N | 检查点得分 |
| started_at / finished_at | datetime(6) | N | |

节点流转：`LOCKED → AVAILABLE（前序 DONE 且达标）→ DONE（检查点 ≥0.8）`。

## 6. quiz_records 测试记录表

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| student_id | bigint | Y | |
| resource_id | bigint | N | 关联 resources.id |
| topic | varchar(128) | N | 冗余主题，便于统计 |
| score | numeric | N | 0~100 |
| answers_json | longtext | N | 学生答案 |
| duration_sec | int | N | 用时 |
| created_at | datetime(6) | Y | |

## 7. learning_events 学习行为日志表

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| student_id | bigint | Y | |
| event_type | varchar(64) | N | 见 API 规范-9 |
| payload_json | longtext | N | 事件附属数据（时长、资源id等） |
| created_at | datetime(6) | Y | |

数据量策略：按月分表（`learning_events_202609`），评估仅查近 30 天。

## 8. tutor_sessions 辅导会话表

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| student_id | bigint | Y | |
| messages_json | longtext | Y | 对话消息数组 |
| resolved | boolean | N | 是否已解决 |
| created_at / updated_at | datetime(6) | Y | |

## 9. assessments 评估记录表

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| student_id | bigint | Y | |
| period | varchar(16) | N | 周号，如 2026-W37 |
| score_total | numeric | N | 综合得分 |
| report_json | longtext | N | 维度得分 + LLM 报告 + 调整指令 |
| created_at | datetime(6) | Y | |

## 10. 认证与 RBAC3 表（`auth_*`）

> 代码：`backend/.../auth/entity/*.java`。首次启动由 `AuthDataInitializer` 写入内置角色/权限/演示账号。
> 详细模型见 [RBAC3 设计](rbac3-design.md)。

### auth_user 用户表

| 列 | 类型 | 说明 |
| --- | --- | --- |
| id | bigint PK | |
| username | varchar(64) UNIQUE | 登录名，小写 |
| display_name | varchar(64) | 昵称 |
| email / phone | varchar(128) / varchar(32) | 唯一，可空 |
| password_salt | varchar(64) | Base64 随机盐 |
| password_hash | varchar(128) | Base64 PBKDF2 派生值 |
| password_algo / password_iterations | varchar / int | `PBKDF2-SHA256` / 210000 |
| status | varchar(16) | ACTIVE / DISABLED |
| failed_attempts / locked_until | int / datetime(6) | 连续失败锁定 |
| token_version | int | 令牌版本，变更即失效旧刷新令牌 |
| last_login_at / last_login_ip | datetime(6) / varchar(64) | |
| created_at / updated_at | datetime(6) | |

### auth_role 角色表

| 列 | 类型 | 说明 |
| --- | --- | --- |
| id | bigint PK | |
| code | varchar(64) UNIQUE | `ROLE_XXX` |
| name / description | varchar | |
| parent_id | bigint | 继承自的基线角色（沿链传递继承） |
| max_members | int | RBAC2 基数上限，空为不限 |
| required_role_id | bigint | 前置角色 |
| built_in / sort_order | boolean / int | |

### auth_permission 权限表

| 列 | 类型 | 说明 |
| --- | --- | --- |
| id | bigint PK | |
| code | varchar(128) UNIQUE | `resource:review`，即 Authority |
| name / type / parent_id | varchar / enum / bigint | 菜单/接口/按钮树 |
| built_in / sort_order | boolean / int | |

### 关系表

| 表 | 关键列 | 说明 |
| --- | --- | --- |
| auth_user_role | user_id, role_id, granted_by, granted_at | 用户-角色授予，唯一约束 |
| auth_role_permission | role_id, permission_id | 角色-权限授予，唯一约束 |
| auth_role_closure | ancestor_id, descendant_id, depth | 继承闭包，含自身 depth=0 |
| auth_constraint | code, type(SSD/DSD), max_roles, enabled | 职责分离约束 |
| auth_constraint_role | constraint_id, role_id | 约束成员 |
| auth_refresh_token | token_hash, user_id, active_role_codes, token_version, expires_at, revoked | 刷新令牌摘要，轮换/吊销 |
| auth_identity | provider, subject, user_id | 外部统一身份映射 |
| auth_audit_log | event_type, username, user_id, success, ip, user_agent, detail, created_at | 安全审计 |

## 11. 索引与约束清单（建议）

| 表 | 索引/约束 | 用途 |
|----|----------|------|
| students | UNIQUE(student_no) | 学号唯一 |
| student_profiles | idx(student_id, version desc) | 取最新画像 |
| resources | idx(student_id, type) | 学生资源列表 |
| path_nodes | idx(path_id, order_index) | 路径顺序读取 |
| learning_events | idx(student_id, created_at) | 行为统计 |
| quiz_records | idx(student_id, created_at) | 评分趋势 |

## 12. 运维采样与推荐结果表（V3 迁移）

> 迁移脚本：`backend/src/main/resources/db/migration/V3__ops_metrics_and_recommendation.sql`

### mq_metric_sample 队列指标采样表

一次采样 × 一个队列一行：队列维度是「每队列一条」，所以不能和全局计数混在同一张表。

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| sampled_at | datetime(6) | Y | 采样时刻（UTC） |
| queue_name | varchar(128) | Y | 主队列 / 重试队列 / DLQ |
| ready_count | bigint | Y | 积压（待消费）消息数 |
| unacked_count | bigint | Y | 已投递未确认数；降级路径拿不到记 0 |
| consumers | int | Y | 在线消费者数 |
| publish_rate | double | Y | 入队速率（条/秒） |
| deliver_rate | double | Y | 投递速率（条/秒） |
| degraded | bit | Y | 该行是否来自降级采集（Management API 不可用） |

索引：`idx_mq_metric_sample_queue_time (queue_name, sampled_at)`，趋势查询按队列 + 时间范围过滤。
保留策略：默认 72 小时，由采样任务每小时顺带清理。

### mq_task_stat_sample 任务/限流计数快照

一次采样一行；计数是累计值，趋势图用相邻桶相减还原增量。

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| sampled_at | datetime(6) | Y | 采样时刻 |
| submitted / done / failed | bigint | Y | 任务提交/完成/失败累计数（Redis `task:stat:*`） |
| allowed / denied | bigint | Y | 限流放行/拒绝累计数（Redis `rl:stat:*`） |
| bucket_tokens | double | Y | 采样时令牌桶剩余令牌（读时补算，不写回 Redis） |
| degraded | bit | Y | 任务计数或限流指标缺失时置位 |

索引：`idx_mq_task_stat_sample_time (sampled_at)`。

### recommendation_result 推荐结果明细

Kafka 学习事件重算出的推荐结果。读路径是 Redis `rec:user:{id}`，这张表用于排查「为什么推了这条」。

| 列 | 类型 | 必填 | 说明 |
|----|------|------|------|
| id | bigint | PK | |
| student_id | bigint | Y | 学生 |
| resource_id | bigint | Y | 命中的资源 |
| topic / resource_type / difficulty | varchar | N | 资源的主题/类型/难度（冗余，便于直接排查） |
| score | double | Y | 召回得分（0~1 加权和） |
| reason | varchar(512) | N | 命中信号，如「主题「递归算法」 · 难度 easy」 |
| trigger_event | varchar(64) | N | 触发重算的事件，如 `kafka:resource_open` |
| created_at | datetime(6) | Y | 生成时间 |

索引：`idx_recommendation_student_time (student_id, created_at)`；明细按 `app.recommendation.result-retention-days`（默认 7 天）滚动清理。
