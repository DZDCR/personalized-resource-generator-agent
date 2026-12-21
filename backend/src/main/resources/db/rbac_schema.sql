-- ============================================================
-- 作业2：RBAC 权限表设计（参考禅道 zt_user / zt_group / zt_grouppriv /
--                        zt_usergroup / zt_dept 的表结构与权限控制方式）
-- 目标数据库：MySQL 8.0
-- 共 6 张表：用户、角色、权限、部门、用户-角色、角色-权限
-- 说明：Spring Boot 开启 spring.jpa.hibernate.ddl-auto=update 时会自动建表，
--       本脚本用于交付与手工初始化，二者结构保持一致。
-- ============================================================

-- 1. 部门表：树形结构，path 形如 ",1,4,"，便于查询子孙部门
CREATE TABLE IF NOT EXISTS sys_dept (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    parent_id   BIGINT,
    name        VARCHAR(128) NOT NULL,
    path        VARCHAR(255),
    sort        INTEGER,
    created_at  DATETIME,
    KEY idx_sys_dept_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='部门表，对应禅道 zt_dept';

-- 2. 系统用户表：登录账号与学员档案分离，student_id 关联 students
CREATE TABLE IF NOT EXISTS sys_user (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    username       VARCHAR(64) NOT NULL,
    password_hash  VARCHAR(128) NOT NULL COMMENT '密码只存哈希',
    real_name      VARCHAR(64),
    email          VARCHAR(128),
    phone          VARCHAR(32),
    dept_id        BIGINT,
    student_id     BIGINT,
    status         VARCHAR(16) NOT NULL,
    created_at     DATETIME,
    updated_at     DATETIME,
    CONSTRAINT uk_sys_user_username UNIQUE (username),
    KEY idx_sys_user_dept (dept_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户表，对应禅道 zt_user';

-- 3. 角色表：对应禅道 zt_group（禅道用“分组”承载角色语义）
CREATE TABLE IF NOT EXISTS sys_role (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    code        VARCHAR(64) NOT NULL,
    name        VARCHAR(64) NOT NULL,
    description VARCHAR(255),
    data_scope  VARCHAR(16) NOT NULL COMMENT '数据范围 ALL/DEPT/SELF',
    created_at  DATETIME,
    CONSTRAINT uk_sys_role_code UNIQUE (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色表，对应禅道 zt_group';

-- 4. 权限表：禅道 zt_grouppriv 的 (module, method) 二元组在本系统中提升为独立权限资源
CREATE TABLE IF NOT EXISTS sys_permission (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    code        VARCHAR(128) NOT NULL,
    name        VARCHAR(64) NOT NULL,
    module      VARCHAR(64),
    method      VARCHAR(16),
    type        VARCHAR(16) NOT NULL COMMENT 'MENU/API/DATA',
    parent_id   BIGINT,
    sort        INTEGER,
    created_at  DATETIME,
    CONSTRAINT uk_sys_permission_code UNIQUE (code),
    KEY idx_sys_permission_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='权限表';

-- 5. 用户-角色关联表：对应禅道 zt_usergroup
CREATE TABLE IF NOT EXISTS sys_user_role (
    id       BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id  BIGINT NOT NULL,
    role_id  BIGINT NOT NULL,
    CONSTRAINT uk_sys_user_role UNIQUE (user_id, role_id),
    KEY idx_sys_user_role_user (user_id),
    KEY idx_sys_user_role_role (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户-角色关联表，对应禅道 zt_usergroup';

-- 6. 角色-权限关联表：对应禅道 zt_grouppriv
CREATE TABLE IF NOT EXISTS sys_role_permission (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    role_id        BIGINT NOT NULL,
    permission_id  BIGINT NOT NULL,
    CONSTRAINT uk_sys_role_permission UNIQUE (role_id, permission_id),
    KEY idx_sys_role_perm_role (role_id),
    KEY idx_sys_role_perm_perm (permission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色-权限关联表，对应禅道 zt_grouppriv';

-- ============================================================
-- 初始化数据：三个内置角色 + 常用权限
-- ============================================================
INSERT IGNORE INTO sys_role (code, name, description, data_scope, created_at)
VALUES ('ADMIN',   '管理员', '拥有全部权限',     'ALL',  NOW()),
       ('TEACHER', '教师',   '查看本部门学习数据', 'DEPT', NOW()),
       ('STUDENT', '学生',   '仅访问本人数据',     'SELF', NOW());

INSERT IGNORE INTO sys_permission (code, name, module, method, type, sort, created_at)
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
       ('rbac:manage',     '权限管理',     'rbac',       'POST', 'API',  120, NOW());

-- ADMIN 绑定全部权限
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r CROSS JOIN sys_permission p
WHERE r.code = 'ADMIN';

-- TEACHER 绑定查看类权限
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.code IN
     ('profile:read', 'resource:read', 'path:read', 'assessment:read',
      'file:upload', 'file:download')
WHERE r.code = 'TEACHER';

-- STUDENT 绑定学习类权限
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.code IN
     ('profile:read', 'resource:read', 'path:read', 'quiz:submit',
      'tutor:chat', 'file:upload', 'file:download')
WHERE r.code = 'STUDENT';
