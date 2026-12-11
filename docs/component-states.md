# 组件与状态清单

本文件对应「Web 应用界面设计」讲座里的组件化与四态要求：**新页面只组合已有组件，不复制粘贴样式，也不遗漏加载 / 空 / 错误 / 正常四态。**

- 设计 token 统一在 `frontend/src/styles/global.css` 的 `:root` 中定义（颜色、字号、间距、圆角、阴影）。
- 基础控件（按钮、输入框、下拉、表格、弹窗）统一使用 Element Plus，并通过 token 覆盖默认主题（见 `global.css` 的 `--el-*` 变量）。
- 页面骨架统一使用 `.page` / `.page-header` / `.page-title` / `.page-subtitle` 全局类。

## 一、自定义组件

| 组件 | 用途 | 主要输入 | 覆盖的状态 | 使用位置 |
| --- | --- | --- | --- | --- |
| `StatePanel.vue` | 数据区的四态容器：骨架加载、失败重试、空态引导、正常内容 | `state`（`loading` / `error` / `empty` / `ready`）、`title`、`description`；默认插槽渲染正常内容，`action` 插槽放空态引导按钮；`retry` 事件 | loading（`el-skeleton` + 文案）、error（图标 + 原因 + 重试按钮）、empty（图标 + 标题 + 描述 + 引导按钮）、ready（透传默认插槽） | `Resources.vue`、`PathMap.vue`、`Dashboard.vue`、`NotFound.vue` |
| `WsProgress.vue` | 多智能体生成任务的实时进度抽屉（WebSocket） | `taskId` | 等待（空态 `el-empty`）、运行中（`el-progress` 不确定态 + Agent 状态标签）、完成（`DONE` 后自动关闭）、失败（`FAILED` 红色标签 + 消息） | `Resources.vue` |
| `ProgressBar.vue` | 生成流程的步骤条（DONE / RUNNING / FAILED / 待开始） | `items: [{ label, status }]` | 四状态各自的图标与颜色，未开始步骤半透明弱化 | 资源生成流程展示 |
| `PathTimeline.vue` | 学习路径时间线 | `steps: [{ topic, status, estimatedTime }]` | `DONE` / `AVAILABLE` / `LOCKED` / `RUNNING` 四类节点样式；空数组显示 `el-empty` | `PathMap.vue` |
| `QuizCard.vue` | 单题练习卡片 | `item`、`index`；`submit` 事件 | 未作答（提交按钮禁用）、已作答（单选禁用 + 正确/错误结果 + 解析） | 题库类资源 |
| `MindmapViewer.vue` | 思维导图 JSON 预览 | `jsonTree`（JSON 字符串） | 空（「暂无思维导图数据」）、有数据（滚动容器）、解析失败（原样输出） | 思维导图类资源 |
| `CodeBlock.vue` | 代码块 + 复制按钮 | `language`、`code` | 默认态；复制按钮可点区域 ≥44×44 | 代码案例类资源 |

> 表格、上传队列、聊天列表等页面级交互直接组合 Element Plus 组件，不另造轮子。

## 二、页面级状态矩阵

| 页面 | loading | empty | error | ready |
| --- | --- | --- | --- | --- |
| 对话学习 `Chat.vue` | 消息区打字态 + spinner；画像按钮 loading | `el-empty` 引导发消息 | 内联错误条 + 重试 | 消息列表 |
| 班级聊天 `RealtimeChat.vue` | `v-loading` 覆盖会话/消息区 | `el-empty`（无会话、无消息、未选中会话） | 内联错误条 + 重试 | 会话 + 消息流 |
| 学习资源 `Resources.vue` | `StatePanel loading` 骨架屏 | `StatePanel empty` + 清空筛选 / 创建主题按钮 | `StatePanel error` + 重试 | 结果列表 + 游标翻页 |
| 资料上传 `Upload.vue` | 队列逐行进度 + 服务端列表 `v-loading` | `el-empty`（暂无待上传/已上传） | `ElMessage.error` + 行内失败状态 | 上传队列与已上传表格 |
| 学习路径 `PathMap.vue` | `StatePanel loading` | `StatePanel empty` + 填写目标按钮 | `StatePanel error` + 重试 | 时间线 + 预估总时长 |
| 效果评估 `Dashboard.vue` | `StatePanel loading` | `StatePanel empty` + 立即加载 | `StatePanel error` + 重试 | 得分 + 维度卡片 + 报告 |
| 日志控制台 `LogConsole.vue` | 查询按钮 loading + 控制台空态 | 控制台空态文案 | 连接状态标记（`streamState`） | 日志流 + 统计 |
| 404 `NotFound.vue` | — | `StatePanel empty` + 返回首页/上一页 | — | — |

## 三、新页面怎么组合

1. **骨架**：根节点用 `.page`，第一块是 `<header class="page-header">`，里面放 `<h1 class="page-title">` 与 `.page-subtitle`；标题文案必须与左侧导航项一致（当前导航项会自动高亮并写入面包屑）。
2. **数据区**：外层 `el-card`，内部只写一个 `<StatePanel>`，用 `v-if / v-else-if / v-else` 依次判断 `loading → error → empty → ready`，正常内容放默认插槽，空态引导按钮放 `#action`。
3. **表单**：`<label class="form-label required" for="...">` 在输入框上方；错误时给输入框加 `is-invalid` 类并渲染 `<p class="form-error" role="alert">`；提交按钮 `:loading` + `:disabled` 防重复，可点区域最小 44×44。
4. **反馈**：超过 300ms 的请求必须有 loading；操作结果用 `ElMessage` 或内联错误条说明原因，不要只写控制台。
5. **样式**：只引用 `global.css` 的变量，不硬编码色值、字号与间距；间距优先使用 `--space-1..6`（4/8/16/24/32/48）。

## 四、无障碍约定

- 图片按钮必须有 `alt` 或 `aria-label`；纯装饰图标加 `aria-hidden="true"`。
- 表单 `label` 用 `for` 绑定输入框 `id`。
- 状态区域使用 `role="status"` / `aria-live="polite"`，错误使用 `role="alert"`。
- 可点区域不小于 44×44；键盘 Tab 顺序保持与 DOM 顺序一致，焦点样式由全局 `:focus-visible` 提供。
