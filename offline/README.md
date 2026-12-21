# 离线部署包

目标机器只需要本目录，不需要项目源码，也不需要联网构建。离线目录通常包含：

```text
offline/
├── learning-system-images.tar        # 13 个运行镜像（很大，不入 Git）
├── learning-system-images.tar.sha256 # 离线包校验和
├── docker-compose.offline.yml        # 无 build 段的离线 Compose
├── .env.offline.example              # 环境变量模板
├── load-and-up.ps1                   # 一键：校验 → load → up → 等健康 → 打开页面
├── load-and-up.bat                   # 双击入口
└── README.md
```

## 一键运行

1. 启动 Docker Desktop。
2. 首次运行前，把 `.env.offline.example` 复制为 `.env.offline`，填入 `OPENAI_API_KEY`（Spring AI 启动校验要求，空值会导致后端启动失败）。
   如果需要修改 `UPLOAD_HOOK_SECRET`，必须同步修改 `TUSD_HOOKS_URL` 里的 `secret=`，否则上传 Hook 会返回 401。
3. 双击 `load-and-up.bat`，或执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\load-and-up.ps1
```

脚本会校验 SHA256、`docker load`、启动 Compose、等待 `/api/ops/health` 健康后打开 `http://localhost`。
默认演示账号：`admin / Admin@12345`。

> `docker compose` 会创建 14 个 Compose 服务；其中 `rustfs-permission-helper` 是一次性初始化容器，
> 完成后退出，常驻运行的是另外 13 个容器。离线 tar 里是 13 个镜像。

## 手动执行

```powershell
docker load -i .\learning-system-images.tar
docker compose -f .\docker-compose.offline.yml --env-file .\.env.offline up -d --no-build
docker compose -f .\docker-compose.offline.yml ps
```

## 停止

```powershell
docker compose -f .\docker-compose.offline.yml down
```

## 说明

- 离线 Compose 已移除 `build:` 段，只使用加载后的镜像；目标机不需要源码或 Maven/Node。
- 首次启动由 Flyway 自动执行 V1–V8 迁移并写入演示账号和初始菜单/字典。
- 目标机如果已经存在 `learning-*` 容器，脚本会停止并提示先清理旧栈，避免端口或容器名冲突。
- 重新生成离线包的步骤见 `docs/deployment-load-balancing.md`。
