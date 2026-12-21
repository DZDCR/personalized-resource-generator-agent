-- 旧 RBAC（/api/rbac）与两套文件上传所需的表。
-- 这些表原先只存在于 db/rbac_schema.sql、db/file_schema.sql 参考脚本中，
-- 而运行期 ddl-auto=none、建表只由 Flyway 负责，故补齐为正式迁移。

-- ---------- 旧 RBAC：部门 / 用户 / 角色 / 权限 / 关联 ----------
create table sys_dept (
    id bigint not null auto_increment,
    parent_id bigint,
    name varchar(128) not null,
    path varchar(255),
    sort integer,
    created_at datetime(6),
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_sys_dept_parent on sys_dept (parent_id);

create table sys_user (
    id bigint not null auto_increment,
    username varchar(64) not null,
    password_hash varchar(128) not null,
    real_name varchar(64),
    email varchar(128),
    phone varchar(32),
    dept_id bigint,
    student_id bigint,
    status varchar(16) not null,
    created_at datetime(6),
    updated_at datetime(6),
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_sys_user_dept on sys_user (dept_id);

alter table sys_user add constraint uk_sys_user_username unique (username);

create table sys_role (
    id bigint not null auto_increment,
    code varchar(64) not null,
    name varchar(64) not null,
    description varchar(255),
    data_scope varchar(16) not null,
    created_at datetime(6),
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

alter table sys_role add constraint uk_sys_role_code unique (code);

create table sys_permission (
    id bigint not null auto_increment,
    code varchar(128) not null,
    name varchar(64) not null,
    module varchar(64),
    method varchar(16),
    type varchar(16) not null,
    parent_id bigint,
    sort integer,
    created_at datetime(6),
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_sys_permission_parent on sys_permission (parent_id);

alter table sys_permission add constraint uk_sys_permission_code unique (code);

create table sys_user_role (
    id bigint not null auto_increment,
    user_id bigint not null,
    role_id bigint not null,
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_sys_user_role_user on sys_user_role (user_id);

create index idx_sys_user_role_role on sys_user_role (role_id);

alter table sys_user_role add constraint uk_sys_user_role unique (user_id, role_id);

create table sys_role_permission (
    id bigint not null auto_increment,
    role_id bigint not null,
    permission_id bigint not null,
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_sys_role_perm_role on sys_role_permission (role_id);

create index idx_sys_role_perm_perm on sys_role_permission (permission_id);

alter table sys_role_permission add constraint uk_sys_role_permission unique (role_id, permission_id);

-- ---------- 文件上传：分片上传（/api/files） ----------
create table sys_file (
    id bigint not null auto_increment,
    file_key varchar(64) not null,
    original_name varchar(255) not null,
    content_type varchar(128),
    size bigint not null,
    sha256 varchar(64),
    total_chunks integer not null,
    status varchar(16) not null,
    storage_path varchar(512),
    owner_id bigint,
    created_at datetime(6),
    completed_at datetime(6),
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_sys_file_sha256 on sys_file (sha256);

create index idx_sys_file_status on sys_file (status);

alter table sys_file add constraint uk_sys_file_key unique (file_key);

create table sys_file_chunk (
    id bigint not null auto_increment,
    file_id bigint not null,
    chunk_index integer not null,
    size bigint not null,
    sha256 varchar(64),
    created_at datetime(6),
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_sys_file_chunk_file on sys_file_chunk (file_id);

alter table sys_file_chunk add constraint uk_sys_file_chunk unique (file_id, chunk_index);

-- ---------- 文件上传：tusd + RustFS（/api/upload） ----------
create table upload_files (
    id bigint not null auto_increment,
    upload_id varchar(255) not null,
    student_id bigint,
    file_name varchar(512) not null,
    content_type varchar(160),
    size_bytes bigint,
    offset_bytes bigint,
    bucket varchar(128),
    object_key varchar(512),
    storage_type varchar(32),
    status varchar(16) not null,
    meta_json json,
    created_at datetime(6),
    finished_at datetime(6),
    updated_at datetime(6),
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_upload_files_student on upload_files (student_id, created_at);

create index idx_upload_files_status on upload_files (status);

alter table upload_files add constraint uk_upload_files_upload_id unique (upload_id);
