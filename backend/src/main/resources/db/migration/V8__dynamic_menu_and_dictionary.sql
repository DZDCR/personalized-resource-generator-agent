-- 动态菜单与数据字典（MyBatis-Plus 数据访问）
-- 菜单树控制前端导航展示，字典表提供可维护的枚举项；两者都由管理端维护。

create table sys_menu (
    id bigint not null auto_increment,
    parent_id bigint,
    name varchar(64) not null,
    path varchar(255),
    component varchar(255),
    icon varchar(64),
    sort_order integer not null default 0,
    permission_code varchar(128),
    visible tinyint(1) not null default 1,
    status tinyint(1) not null default 1,
    created_at datetime(6) not null default current_timestamp(6),
    updated_at datetime(6) not null default current_timestamp(6) on update current_timestamp(6),
    primary key (id),
    key idx_sys_menu_parent (parent_id),
    key idx_sys_menu_sort (sort_order)
) engine=InnoDB default charset=utf8mb4;

create table sys_dict_type (
    id bigint not null auto_increment,
    type_code varchar(64) not null,
    type_name varchar(64) not null,
    status tinyint(1) not null default 1,
    remark varchar(255),
    created_at datetime(6) not null default current_timestamp(6),
    updated_at datetime(6) not null default current_timestamp(6) on update current_timestamp(6),
    primary key (id),
    unique key uk_sys_dict_type_code (type_code)
) engine=InnoDB default charset=utf8mb4;

create table sys_dict_item (
    id bigint not null auto_increment,
    type_code varchar(64) not null,
    item_value varchar(128) not null,
    item_label varchar(128) not null,
    sort_order integer not null default 0,
    status tinyint(1) not null default 1,
    remark varchar(255),
    created_at datetime(6) not null default current_timestamp(6),
    updated_at datetime(6) not null default current_timestamp(6) on update current_timestamp(6),
    primary key (id),
    unique key uk_sys_dict_item (type_code, item_value),
    key idx_sys_dict_item_type (type_code)
) engine=InnoDB default charset=utf8mb4;

-- 默认菜单与现有前端路由保持一致；新增的菜单管理 / 字典管理挂在权限中心下。
insert into sys_menu
    (id, parent_id, name, path, component, icon, sort_order, permission_code, visible, status)
values
    (1, null, '对话学习', '/', 'Chat', 'ChatDotRound', 10, null, 1, 1),
    (2, null, '班级聊天', '/im', 'RealtimeChat', 'ChatLineRound', 20, null, 1, 1),
    (3, null, '学习资源', '/resources', 'Resources', 'Collection', 30, null, 1, 1),
    (4, null, '资料上传', '/upload', 'Upload', 'UploadFilled', 40, null, 1, 1),
    (5, null, '个性化推荐', '/recommendations', 'Recommendations', 'MagicStick', 50, null, 1, 1),
    (6, null, '学习路径', '/path', 'PathMap', 'Guide', 60, null, 1, 1),
    (7, null, '效果评估', '/dashboard', 'Dashboard', 'DataAnalysis', 70, null, 1, 1),
    (8, null, '数据大屏', null, null, 'Monitor', 80, 'system:ops', 1, 1),
    (9, 8, '业务数据大屏', '/business-dashboard', 'BusinessDashboard', 'DataBoard', 10, 'system:ops', 1, 1),
    (10, 8, '安全运维大屏', '/ops', 'OpsMonitor', 'Odometer', 20, 'system:ops', 1, 1),
    (11, null, '日志控制台', '/logs', 'LogConsole', 'Document', 90, 'system:ops', 1, 1),
    (12, null, '权限中心', null, null, 'Lock', 100, 'rbac:admin', 1, 1),
    (13, 12, '用户管理', '/admin/users', 'admin/Users', 'User', 10, 'rbac:user:read', 1, 1),
    (14, 12, '角色管理', '/admin/roles', 'admin/Roles', 'UserFilled', 20, 'rbac:role:read', 1, 1),
    (15, 12, '权限管理', '/admin/permissions', 'admin/Permissions', 'Key', 30, 'rbac:permission:read', 1, 1),
    (16, 12, '职责分离约束', '/admin/constraints', 'admin/Constraints', 'Warning', 40, 'rbac:constraint:read', 1, 1),
    (17, 12, '审计日志', '/admin/audit', 'admin/Audit', 'Tickets', 50, 'rbac:audit:read', 1, 1),
    (18, 12, '菜单管理', '/admin/menus', 'admin/Menus', 'Menu', 60, 'system:ops', 1, 1),
    (19, 12, '字典管理', '/admin/dictionaries', 'admin/Dictionaries', 'Notebook', 70, 'system:ops', 1, 1);

-- 初始字典：资源类型、难度、资源状态、账号状态
insert into sys_dict_type (type_code, type_name, status, remark) values
    ('resource_type', '资源类型', 1, '多智能体生成的资源类型'),
    ('difficulty', '资源难度', 1, '资源难度档位'),
    ('resource_status', '资源状态', 1, '资源审核与发布状态'),
    ('user_status', '账号状态', 1, '用户账号状态');

insert into sys_dict_item (type_code, item_value, item_label, sort_order, status, remark) values
    ('resource_type', 'DOC', '文档', 10, 1, '结构化学习文档'),
    ('resource_type', 'MINDMAP', '思维导图', 20, 1, '知识点思维导图'),
    ('resource_type', 'QUIZ', '测验', 30, 1, '练习题与答案'),
    ('resource_type', 'READING', '阅读材料', 40, 1, '扩展阅读'),
    ('resource_type', 'VIDEO_SCRIPT', '视频脚本', 50, 1, '教学视频脚本'),
    ('resource_type', 'CODE', '代码示例', 60, 1, '可运行代码示例'),
    ('difficulty', 'easy', '简单', 10, 1, null),
    ('difficulty', 'medium', '中等', 20, 1, null),
    ('difficulty', 'hard', '困难', 30, 1, null),
    ('resource_status', 'DRAFT', '草稿', 10, 1, null),
    ('resource_status', 'IN_REVIEW', '待审核', 20, 1, null),
    ('resource_status', 'APPROVED', '已通过', 30, 1, null),
    ('resource_status', 'PUBLISHED', '已发布', 40, 1, null),
    ('resource_status', 'REJECTED', '已拒绝', 50, 1, null),
    ('user_status', 'ACTIVE', '正常', 10, 1, null),
    ('user_status', 'DISABLED', '禁用', 20, 1, null);
