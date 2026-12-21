# 部署与负载均衡

## 1. 多阶段后端镜像

[docker/Dockerfile.backend](../docker/Dockerfile.backend) 使用 Maven + JRE 两阶段构建：

1. `maven:3.9-eclipse-temurin-21` 阶段执行 `mvn download` 依赖缓存和 `mvn package`；
2. `eclipse-temurin:21-jre-alpine` 阶段只复制 `target/*.jar`。

因此从干净仓库 `docker compose build backend` 即可，不再依赖宿主机先执行 `mvn package`。
网关 [docker/Dockerfile.gateway](../docker/Dockerfile.gateway) 同理。

## 2. Nginx upstream 负载均衡

[frontend/nginx.conf](../frontend/nginx.conf) 中配置：

```nginx
upstream learning_backend {
    ip_hash;
    server backend:8080 max_fails=3 fail_timeout=30s;
    server backend2:8080 max_fails=3 fail_timeout=30s;
    keepalive 32;
}
```

`/api` 与 `/ws` 都代理到 `learning_backend`，响应头 `X-Upstream` 可以看到实际命中的实例。

> 当前验证码、上传会话、聊天历史、WebSocket 会话等仍有进程内状态，所以使用 `ip_hash`
> 做会话粘滞。这样同一个客户端的 API 与 WebSocket 会固定命中同一个后端，功能不受影响。
> 如果后续要改成纯轮询/`least_conn`，需要先把这些状态迁移到 Redis 或使用共享会话存储。

Compose 中：

- `backend`：8080 对外，负责首次启动的 RBAC/示例群聊种子数据；
- `backend2`：仅容器内暴露 8080，`depends_on: backend healthy`，并关闭重复种子（`AUTH_SEED_ENABLED=false`、`APP_IM_SEED_DEMO=false`）；
- `frontend`：Nginx 等待 `backend` 与 `backend2` 都通过健康检查后启动，避免冷启动 502。

## 3. Elasticsearch

`docker-compose.yml` 增加单节点 `elasticsearch:8.13.4`：

- 端口 `9200`；
- `xpack.security.enabled=false`（仅开发环境）；
- JVM `-Xms512m -Xmx512m`；
- 数据卷 `es_data`。

后端优先用 ES 检索资源索引 `learning_resources`；索引不存在时自动创建，并从数据库全量导入。
ES 未启动/连接失败时，[ResourceSearchService](../backend/src/main/java/com/example/learning/search/ResourceSearchService.java)
自动降级到原有进程内倒排索引，不会让资源搜索接口 500。ES 恢复后定时任务会补建索引。

## 4. 网关限流

`gateway` 是独立 Spring Cloud Gateway 服务，监听 8088，使用 Redis `RequestRateLimiter`：

- 默认每个 key 每秒补充 10 个令牌；
- 桶容量 20；
- 优先按 `X-User-Id` 限流，没有该请求头时按客户端 IP；
- 路由 `/api/**` 转发到后端。

启动：

```bash
# 方式一：Docker 完整栈
docker compose -f docker/docker-compose.yml up -d gateway

# 方式二：宿主机开发（需 Redis 已启动）
cd gateway
powershell -ExecutionPolicy Bypass -File .\run.ps1
```

验证：

```bash
for i in $(seq 1 30); do
  curl -o /dev/null -s -w '%{http_code}\n' http://localhost:8088/api/ops/health
done
```

桶容量 20，连续快速请求 30 次，前面的请求返回 200，后续会出现 429。

## 5. 容器内服务地址与端口覆盖

后端在 Compose 内运行时，除了数据源还必须使用容器网络地址，否则会出现“接口 200、上传失败”的假正常：

- `RUSTFS_ENDPOINT=http://rustfs:9000`：对象存储；
- `TUSD_BASE_URL=http://tusd:1080`：服务端终止 tus 上传；
- `RABBITMQ_MANAGEMENT_URL=http://rabbitmq:15672`：运维大屏读取队列指标的 Management API；
- `SPRING_ELASTICSEARCH_URIS=http://elasticsearch:9200`：资源检索索引。

这些变量已经在 `docker/docker-compose.yml` 的 backend/backend2 中配置。宿主机开发时继续使用默认的
`localhost:9000/1080/9200/15672`，不需要修改代码。

上传链路还需要：

- `UPLOAD_SIGNING_KEY`：上传凭证 HMAC 密钥；
- `UPLOAD_HOOK_SECRET`：tusd Hook 回调共享密钥。`TUSD_HOOKS_URL` 必须带 `?secret=<同一个值>`，
  否则 `/api/upload/hooks` 会返回 401；Compose 已给出一致的开发默认值，生产环境用 `.env` 覆盖；
- `OPENAI_API_KEY`：通过 `.env` 或系统环境注入，不要写进仓库；Spring AI 启动时会校验，空值会导致后端启动失败。

> 从旧数据卷升级时注意：旧的 V6 迁移是菜单/字典，远程分支新增的 V6/V7 是上传迁移，
> 菜单/字典迁移已顺延为 V8。旧的 `flyway_schema_history` 会出现 V6 校验冲突，演示环境建议先备份再清空
> 数据卷，让 Flyway 重新执行 V1–V8。

空库首次启动时，backend 额外设置 `APP_RESOURCE_SEED_DEMO=true`，自动写入演示资源，
避免资源检索页和业务大屏首次演示没有数据；backend2 设置为 `false`，避免重复初始化。

需要更换宿主机端口时可用 `docker/.env` 或环境变量覆盖：

```text
MYSQL_HOST_PORT=3306
REDIS_HOST_PORT=6379
KAFKA_HOST_PORT=9092
BACKEND_HOST_PORT=8080
FRONTEND_HOST_PORT=80
GATEWAY_HOST_PORT=8088
```

## 6. 离线镜像 tar 与一键包

> 代码更新后旧 tar 不会自动更新，必须重新构建并导出；离线包里的后端镜像要包含本次合并后的上传、ES、菜单字典和 V6–V8 迁移。

联网机器执行（PowerShell）：

```powershell
docker compose -f docker/docker-compose.yml build
$images = docker compose -f docker/docker-compose.yml config --images | Sort-Object -Unique
docker save -o offline/learning-system-images.tar $images
$hash = (Get-FileHash offline/learning-system-images.tar -Algorithm SHA256).Hash
"$hash  learning-system-images.tar" | Set-Content offline/learning-system-images.tar.sha256 -Encoding ASCII
```

`offline/` 目录现在包含：

```text
offline/
├── learning-system-images.tar        # 13 个运行镜像（大文件，不入 Git）
├── learning-system-images.tar.sha256
├── docker-compose.offline.yml        # 已移除 build 段的离线 Compose
├── .env.offline.example              # 环境变量模板
├── load-and-up.ps1                   # 校验 → load → up → 等健康 → 打开页面
├── load-and-up.bat                   # 双击入口
└── README.md
```

目标离线机器只需要 `offline/` 目录：

```powershell
copy .env.offline.example .env.offline
# 在 .env.offline 填入 OPENAI_API_KEY；如改 UPLOAD_HOOK_SECRET，同步修改 TUSD_HOOKS_URL 的 secret
.\load-and-up.bat
```

脚本会校验 SHA256、执行 `docker load`、用 [offline/docker-compose.offline.yml](../offline/docker-compose.offline.yml)
和 `.env.offline` 启动、等待 `/api/ops/health` 健康后打开 `http://localhost`。
Compose 共 14 个服务，其中 `rustfs-permission-helper` 是一次性初始化容器，常驻容器为 13 个；tar 里是 13 个镜像。

当前工作区离线包：约 1.99 GB（1,994,352,128 bytes），SHA256 为
`65914FCB3FD4785CBD5D2202C8056BA9D6D6AFBBB36E9DF120A9F945CB866667`，以 `.sha256` 文件为准。

## 7. 系统部署演示步骤（变更后）

以下步骤中，只有“干净环境启动”“上传链路”“离线镜像”三点有实质变化；Nginx 双后端、Gateway 限流、
RBAC 登录、业务大屏和 ES 检索的演示方式与之前相同。

### 7.1 干净环境启动（有变化）

```powershell
Set-Location 'D:\App Program\personalized-resource-generator-agent'
# 会删除演示数据卷；已有需要保留的数据先备份 mysql_data
docker compose -f docker/docker-compose.yml down -v
docker compose -f docker/docker-compose.yml up -d --build
docker compose -f docker/docker-compose.yml ps
curl.exe -s http://127.0.0.1/api/ops/health
```

- 新代码首次启动由 Flyway 执行 **V1–V8**，并写入演示账号和初始菜单/字典。
- 旧的 V6 菜单迁移与新 V6/V7 上传迁移冲突，因此必须使用干净数据卷或做数据迁移。
- `docker compose ps` 会看到 13 个常驻容器，加上 `rustfs-permission-helper` 一次性初始化服务共 14 个 Compose 服务。
- 健康接口通过后再打开 `http://127.0.0.1`，避免冷启动期间 Nginx 先起来看到 502。

### 7.2 Nginx 与限流（与之前一样）

按之前的演示方式展示 Nginx upstream 双后端、`X-Upstream` 响应头和 Gateway 并发限流即可。
本次只给 backend2 增加了健康检查，并让 Nginx 等两个后端都健康后再启动，原有演示现象不变。

### 7.3 登录与功能（与之前一样）

按之前的顺序演示 admin / student 登录、权限中心、动态菜单/字典、大屏与 ES 检索。

### 7.4 上传链路（有变化）

- 用 admin / student 登录后，仍按之前的“小文件上传 + 大文件分片上传”演示；
- 新版本额外支持**秒传/去重**：相同 SHA-256 的文件在 `/api/upload/check` 两步挑战通过后直接命中；
- 如果使用自定义 `.env`，必须保证 `UPLOAD_HOOK_SECRET` 与 `TUSD_HOOKS_URL` 中的 `secret=` 相同，否则 tusd Hook 会返回 401。

### 7.5 离线镜像（有变化）

按 6 节重新生成的 tar 和新 `load-and-up` 脚本演示：目标机器只需 `offline/` 目录，
脚本完成校验、加载、启动和健康检查，不再需要源码、Maven 或 Node。
