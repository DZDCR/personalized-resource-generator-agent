-- ============================================================
-- 作业2：RBAC 权限表设计（参考禅道 zt_user / zt_group / zt_grouppriv /
--                        zt_usergroup / zt_dept 的表结构与权限控制方式）
-- 目标数据库：PostgreSQL 16
-- 共 6 张表：用户、角色、权限、部门、用户-角色、角色-权限
-- 说明：Spring Boot 开启 spring.jpa.hibernate.ddl-auto=update 时会自动建表，
--       本脚本用于交付与手工初始化，二者结构保持一致。
-- ============================================================

-- 1. 部门表：树形结构，path 形如 ",1,4,"，便于查询子孙部门
CREATE TABLE IF NOT EXISTS sys_dept (
    id          BIGSERIAL PRIMARY KEY,
    parent_id   BIGINT,
    name        VARCHAR(128) NOT NULL,
    path        VARCHAR(255),
    sort        INTEGER,
    created_at  TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_sys_dept_parent ON sys_dept (parent_id);
COMMENT ON TABLE sys_dept IS '部门表，对应禅道 zt_dept';

-- 2. 系统用户表：登录账号与学员档案分离，student_id 关联 students
CREATE TABLE IF NOT EXISTS sys_user (
    id             BIGSERIAL PRIMARY KEY,
    username       VARCHAR(64) NOT NULL,
    password_hash  VARCHAR(128) NOT NULL,
    real_name      VARCHAR(64),
    email          VARCHAR(128),
    phone          VARCHAR(32),
    dept_id        BIGINT,
    student_id     BIGINT,
    status         VARCHAR(16) NOT NULL,
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    CONSTRAINT uk_sys_user_username UNIQUE (username)
);
CREATE INDEX IF NOT EXISTS idx_sys_user_dept ON sys_user (dept_id);
COMMENT ON TABLE sys_user IS '系统用户表，对应禅道 zt_user；密码只存哈希';

-- 3. 角色表：对应禅道 zt_group（禅道用“分组”承载角色语义）
CREATE TABLE IF NOT EXISTS sys_role (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(64) NOT NULL,
    name        VARCHAR(64) NOT NULL,
    description VARCHAR(255),
    data_scope  VARCHAR(16) NOT NULL,
    created_at  TIMESTAMP,
    CONSTRAINT uk_sys_role_code UNIQUE (code)
);
COMMENT ON TABLE sys_role IS '角色表，对应禅道 zt_group；data_scope 控制数据范围 ALL/DEPT/SELF';

-- 4. 权限表：禅道 zt_grouppriv 的 (module, method) 二元组在本系统中提升为独立权限资源
CREATE TABLE IF NOT EXISTS sys_permission (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(128) NOT NULL,
    name        VARCHAR(64) NOT NULL,
    module      VARCHAR(64),
    method      VARCHAR(16),
    type        VARCHAR(16) NOT NULL,
    parent_id   BIGINT,
    sort        INTEGER,
    created_at  TIMESTAMP,
    CONSTRAINT uk_sys_permission_code UNIQUE (code)
);
CREATE INDEX IF NOT EXISTS idx_sys_permission_parent ON sys_permission (parent_id);
COMMENT ON TABLE sys_permission IS '权限表；type=MENU/API/DATA';

-- 5. 用户-角色关联表：对应禅道 zt_usergroup
CREATE TABLE IF NOT EXISTS sys_user_role (
    id       BIGSERIAL PRIMARY KEY,
    user_id  BIGINT NOT NULL,
    role_id  BIGINT NOT NULL,
    CONSTRAINT uk_sys_user_role UNIQUE (user_id, role_id)
);
CREATE INDEX IF NOT EXISTS idx_sys_user_role_user ON sys_user_role (user_id);
CREATE INDEX IF NOT EXISTS idx_sys_user_role_role ON sys_user_role (role_id);
COMMENT ON TABLE sys_user_role IS '用户-角色关联表，对应禅道 zt_usergroup';

-- 6. 角色-权限关联表：对应禅道 zt_grouppriv
CREATE TABLE IF NOT EXISTS sys_role_permission (
    id             BIGSERIAL PRIMARY KEY,
    role_id        BIGINT NOT NULL,
    permission_id  BIGINT NOT NULL,
    CONSTRAINT uk_sys_role_permission UNIQUE (role_id, permission_id)
);
CREATE INDEX IF NOT EXISTS idx_sys_role_perm_role ON sys_role_permission (role_id);
CREATE INDEX IF NOT EXISTS idx_sys_role_perm_perm ON sys_role_permission (permission_id);
COMMENT ON TABLE sys_role_permission IS '角色-权限关联表，对应禅道 zt_grouppriv';

-- ============================================================
-- 初始化数据：三个内置角色 + 常用权限
-- ============================================================
INSERT INTO sys_role (code, name, description, data_scope, created_at)
VALUES ('ADMIN',   '管理员', '拥有全部权限',     'ALL',  NOW()),
       ('TEACHER', '教师',   '查看本部门学习数据', 'DEPT', NOW()),
       ('STUDENT', '学生',   '仅访问本人数据',     'SELF', NOW())
ON CONFLICT (code) DO NOTHING;

INSERT INTO sys_permission (code, name, module, method, type, sort, created_at)
VALUES ('profile:read',    '查看学习画像', 'profile',    'GET',  'API',   10, NOW()),
       ('profile:write',   '更新学习画像', 'profile',    'POST', 'API',   20, NOW()),
       ('resource:read',   '查看学习资源', 'resource',   'GET',  'API',   30, NOW()),
       ('resource:generate', '生成学习资源', 'resource', 'POST', 'API',   40, NOW()),
       ('path:read',       '查看学习路径', 'path',       'GET',  'API',   50, NOW()),
       ('path:generate',   '生成学习路径', 'path',       'POST', 'API',   60, NOW()),
       ('assessment:read', '查看评估报告', 'assessment', 'GET',  'API',   70, NOW()),
       ('quiz:submit',     '提交测试',     'quiz',       'POST', 'API',   80, NOW()),
       ('tutor:chat',      'AI 辅导问答',  'tutor',      'POST', 'API',   90, NOW()),
       ('file:upload',     '上传文件',     'file',       'POST', 'API',  100, NOW()),
       ('file:download',   '下载文件',     'file',       'GET',  'API',  110, NOW()),
       ('rbac:manage',     '权限管理',     'rbac',       'POST', 'API',  120, NOW())
ON CONFLICT (code) DO NOTHING;

-- ADMIN 绑定全部权限
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r CROSS JOIN sys_permission p
WHERE r.code = 'ADMIN'
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- TEACHER 绑定查看类权限
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.code IN
     ('profile:read', 'resource:read', 'path:read', 'assessment:read',
      'file:upload', 'file:download')
WHERE r.code = 'TEACHER'
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- STUDENT 绑定学习类权限
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.code IN
     ('profile:read', 'resource:read', 'path:read', 'quiz:submit',
      'tutor:chat', 'file:upload', 'file:download')
WHERE r.code = 'STUDENT'
ON CONFLICT (role_id, permission_id) DO NOTHING;
