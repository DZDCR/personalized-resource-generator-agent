# 实时聊天接口与协议

> 版本：v1.1  
> 范围：课程群 / 师生私聊、WebSocket 实时收发、REST 历史消息、已读游标、离线补拉、多设备会话。

## 1. 实现概览

| 层 | 实现 |
|----|------|
| 连接 | Spring WebSocket `/ws/im?token={accessToken}` |
| 持久化 | MySQL：`chat_conversations` / `chat_members` / `chat_messages` |
| 会话路由 | 单实例 `ImSessionRegistry`（userId → WebSocketSession） |
| 幂等 | `clientMsgId` + `(sender_id, client_msg_id)` 唯一约束 |
| 定序 | 发送时锁会话行，`last_seq + 1` 分配会话内 seq |
| 未读 | 成员 `last_read_seq` 与消息 seq 计算 |
| 离线 | 消息落库，上线后 REST 按 `afterSeq` 增量拉取 |

> 当前为课程项目 MVP：单实例内存路由、文本消息。生产可替换为 Redis 路由 + 网关集群、Kafka 消息日志、对象存储和厂商推送。

## 2. 身份与演示数据

班级聊天已与 RBAC 登录体系绑定：

- 每个 `auth_user` 通过 `student_id` 唯一对应一个 `students` 档案（聊天账号），不存在一个账号对应多个聊天身份的情况；
- REST 接口使用 `Authorization: Bearer <accessToken>` 鉴权，WebSocket 握手使用 `?token=<accessToken>`；
- 服务端始终以登录令牌解析出的聊天身份为准。请求体/查询参数里的 `studentId` 仅用于兼容旧客户端，必须与登录账号一致，否则返回 `40301`；
- 登录界面之外不再提供切换账号/切换聊天身份的入口；切换账号必须先退出登录再重新登录；
- 右上角的“切换角色”入口已移除，角色由登录账号的 RBAC 授权决定。

首次启动（`app.im.seed-demo=true`）会确保至少存在三名聊天账号，把**所有已绑定的聊天账号**加入“示例群聊”，并写入一条欢迎消息。示例群聊首批成员仍来自 `demo-001/002/003`，后续由各 RBAC 账号自动补建的聊天身份继续加入。

## 3. REST API

所有接口均需要登录令牌：`Authorization: Bearer <accessToken>`。所有响应统一为 `ApiResult`：`{ "code": 0, "message": "success", "data": ... }`。

### 3.1 聊天账号列表

```http
GET /api/im/demo/users
```

```json
{"code":0,"message":"success","data":[
  {"id":1,"studentNo":"demo-001","name":"李同学"},
  {"id":4,"studentNo":"u-1","name":"系统管理员"}
]}
```

### 3.2 会话列表

```http
GET /api/im/conversations?studentId=2
```

```json
{"code":0,"message":"success","data":[{
  "id":1,
  "type":"GROUP",
  "title":"示例群聊",
  "lastSeq":4,
  "unreadCount":2,
  "lastMessagePreview":"大家好",
  "lastMessageAt":"2026-11-23T03:31:19Z",
  "members":[
    {"userId":1,"displayName":"李同学","role":"OWNER"},
    {"userId":4,"displayName":"系统管理员","role":"MEMBER"}
  ]
}]}
```

### 3.3 创建私聊 / 群聊

```http
POST /api/im/conversations/direct
Content-Type: application/json

{"studentId":2,"peerId":1}
```

```http
POST /api/im/conversations/group
Content-Type: application/json

{"studentId":1,"title":"示例群聊","memberIds":[1,2,3]}
```

重复创建同一对用户的私聊会复用已有会话。

### 3.4 历史消息 / 增量补拉

```http
GET /api/im/conversations/1/messages?studentId=2&afterSeq=0&limit=50
```

- `afterSeq=0`：返回最近 `limit` 条，按 seq 升序。
- `afterSeq>0`：返回 seq 大于该值的消息，用于断线重连补拉。
- `hasMore=true` 表示还有更早/更多消息。

```json
{"code":0,"message":"success","data":{
  "messages":[{
    "id":2,"conversationId":1,"seq":2,"senderId":2,
    "senderName":"用户B","type":"TEXT","content":"大家好",
    "clientMsgId":"...","createdAt":"2026-11-23T03:21:38Z"
  }],
  "lastSeq":2,
  "hasMore":false
}}
```

### 3.5 REST 发送（WS 不可用时的兜底）

```http
POST /api/im/conversations/1/messages
Content-Type: application/json

{"studentId":2,"clientMsgId":"uuid","content":"大家好"}
```

服务端同样执行幂等、定序、落库和广播。

### 3.6 已读

```http
POST /api/im/conversations/1/read
Content-Type: application/json

{"studentId":2,"seq":4}
```

返回 `{"unreadCount":0}`。

## 4. WebSocket 协议

连接（先登录取得访问令牌）：

```text
ws://localhost:8080/ws/im?token=<accessToken>
```

非浏览器客户端也可以改用 `Authorization: Bearer <accessToken>` 请求头完成握手。握手成功后，服务端把连接绑定到登录账号的聊天身份；消息体里不再接受 `studentId`。

> 示例中 REST 请求保留了 `studentId` 参数以兼容旧客户端；它必须等于当前登录账号绑定的 `student_id`，新客户端可以省略。

统一信封：

```json
{"v":1,"type":"message.send","requestId":"r1","ts":1763865600000,"payload":{}}
```

### 4.1 客户端 → 服务端

| type | payload | 说明 |
|------|---------|------|
| `ping` | 无 | 心跳 |
| `message.send` | `conversationId, clientMsgId, content` | 发送文本消息 |
| `message.read` | `conversationId, seq` | 上报已读 |

### 4.2 服务端 → 客户端

| type | payload | 说明 |
|------|---------|------|
| `connected` | `userId, serverTime, heartbeatSeconds` | 连接成功 |
| `pong` | `serverTime` | 心跳响应 |
| `message.ack` | `MessageDto` | 发送成功（含 `id/seq`） |
| `message.new` | `MessageDto` | 新消息（发送方当前连接只收 ACK） |
| `message.read` | `conversationId, userId, seq, unreadCount` | 同账号其他设备已读同步 |
| `message.read.ok` | `conversationId, seq, unreadCount` | 已读上报结果 |
| `error` | `code, message` | 业务/协议错误 |

### 4.3 发送示例

```json
{"v":1,"type":"message.send","requestId":"r1","payload":{
  "conversationId":1,"clientMsgId":"2f1c9e0a","content":"这道题怎么做？"}}
```

```json
{"v":1,"type":"message.ack","requestId":"r1","payload":{
  "id":3,"conversationId":1,"seq":3,"senderId":2,"senderName":"用户B",
  "content":"这道题怎么做？","clientMsgId":"2f1c9e0a","createdAt":"..."}}
```

## 5. 可靠性约定

- **不丢**：先落库再 ACK；消息表持久化，重连后按 `afterSeq` 补拉。
- **不重**：`client_msg_id` 唯一；重试复用同一 ID，服务端返回已有消息。
- **有序**：同一会话发送时锁行分配 seq；客户端按 seq 排序，不依赖时间戳。
- **离线**：前端 localStorage outbox 暂存；重连后自动重发，收到 ACK 后移除。
- **多端**：同一账号多个 WebSocket 连接都会注册；发送方当前连接收 ACK，其他设备收 `message.new`。

## 6. 本地演示（需 MySQL，无 Docker）

后端内置 `demo` profile（MySQL + 演示数据），不需要 Redis：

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

启动后访问 `http://localhost:8080/api/ops/health` 应返回 `UP`。再启动前端：

```bash
cd frontend
npm install
npm run dev
# 打开 http://localhost:5173/im
```

> 不要使用 `mvn spring-boot:run -Dspring-boot.run.useTestClasspath=true`。当前项目路径包含中文时，Spring Boot Maven Plugin 的 `@argfile` 可能丢失 `target/classes`，表现为 `ClassNotFoundException: com.example.learning.LearningApplication`。`run-demo` 脚本改为直接读取 UTF-8 classpath 后用 `java -cp` 启动，已规避该问题。

演示库为 MySQL 的 `learning` 库，重启后数据保留；生产同样使用 `application.yml` 中的 MySQL 配置。

## 7. 后续演进

- 网关集群 + Redis 路由，替换单实例 `ImSessionRegistry`
- Kafka 消息日志与按会话分区，支持大群 fanout
- 大群读扩散 / 在线信号推送
- 图片、文件、代码块、公式消息
- 厂商离线推送、消息搜索、举报与内容审核
- 细粒度的聊天权限点（当前登录账号自动拥有其聊天身份）
