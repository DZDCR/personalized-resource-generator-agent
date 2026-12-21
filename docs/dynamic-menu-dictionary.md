# 动态菜单与数据字典（MyBatis-Plus）

本次新增的配置类数据使用 **MyBatis-Plus** 访问，与既有 Spring Data JPA 业务实体共用同一个 MySQL
DataSource；表结构仍由 Flyway 统一维护（`V8__dynamic_menu_and_dictionary.sql`）。

## 数据表

| 表 | 用途 | 关键字段 |
|----|------|----------|
| `sys_menu` | 动态侧边栏菜单树 | `parent_id`、`name`、`path`、`component`、`permission_code`、`visible`、`status`、`sort_order` |
| `sys_dict_type` | 字典类型 | `type_code`（唯一）、`type_name`、`status`、`remark` |
| `sys_dict_item` | 字典项 | `type_code`、`item_value`、`item_label`、`sort_order`、`status`、`remark` |

## 后端接口

### 用户侧

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/menus` | 当前 JWT 用户可见的菜单树，按 `permission_code` 和角色过滤 |
| GET | `/api/dict` | 启用的字典类型 |
| GET | `/api/dict/{typeCode}` | 某个字典类型的启用项 |

### 管理侧（`system:ops` 或 `ROLE_SYS_ADMIN`）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET/POST | `/api/admin/menus` | 查询完整菜单树 / 新增菜单 |
| PUT/DELETE | `/api/admin/menus/{id}` | 修改 / 删除菜单 |
| GET/POST | `/api/admin/dictionaries` | 查询 / 新增字典类型 |
| PUT/DELETE | `/api/admin/dictionaries/{id}` | 修改 / 删除字典类型（级联删除其字典项） |
| GET/POST | `/api/admin/dictionaries/{typeCode}/items` | 查询 / 新增字典项 |
| PUT/DELETE | `/api/admin/dictionaries/items/{id}` | 修改 / 删除字典项 |

## 前端

- 侧边栏由 `App.vue` 调用 `/api/menus` 渲染，支持 `/admin` 下的“菜单管理”和“字典管理”；
- 权限中心新增两个标签页：`/admin/menus`、`/admin/dictionaries`；
- 菜单保存/删除后触发 `menu-changed` 事件，侧边栏立即刷新；
- 字典管理页左侧维护字典类型，右侧维护当前类型的字典项，可增删改查。

## 菜单权限过滤规则

1. 只返回 `status=true` 且 `visible=true` 的菜单；
2. 菜单 `permission_code` 为空表示登录即可见；否则需要 JWT 权限码包含该值；
3. `ROLE_SYS_ADMIN` 拥有全部菜单；
4. 上级菜单不可见时，整棵子树不渲染，避免出现没有入口的孤儿菜单。
