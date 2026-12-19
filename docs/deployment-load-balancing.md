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
- `frontend`：Nginx 等待两个后端后启动。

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

空库首次启动时，backend 额外设置 `APP_RESOURCE_SEED_DEMO=true`，自动写入演示资源，
避免资源检索页和业务大屏首次演示没有数据；backend2 设置为 `false`，避免重复初始化。

需要更换宿主机端口时可用 `docker/.env` 或环境变量覆盖：

```text
MYSQL_HOST_PORT=3306
REDIS_HOST_PORT=6379
BACKEND_HOST_PORT=8080
FRONTEND_HOST_PORT=80
GATEWAY_HOST_PORT=8088
```

## 6. 离线镜像 tar

联网机器执行：

```bash
docker compose -f docker/docker-compose.yml build
docker compose -f docker/docker-compose.yml pull
docker save -o offline/learning-system-images.tar \
  $(docker compose -f docker/docker-compose.yml images -q | sort -u)
```

当前工作区生成的离线包：

```text
offline/learning-system-images.tar
offline/learning-system-images.tar.sha256
```

目标离线机器：

```bash
docker load -i offline/learning-system-images.tar
docker compose -f docker/docker-compose.yml up -d --no-build
```

离线 tar 包含运行镜像；首次使用仍需准备项目源码/Compose 文件和 `docker/.env`（如端口覆盖、OpenAI Key）。
