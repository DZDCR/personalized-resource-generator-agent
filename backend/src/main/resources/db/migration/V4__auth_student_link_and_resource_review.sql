-- 登录用户 ↔ 学生档案映射；资源审核状态与版本。
-- 认证主体（auth_user）只负责登录与授权，学习数据一律以 students.id 归属。
-- 已有演示账号回填到对照的学生行，避免旧数据（resources.student_id = 1）在登录后看不到。

alter table auth_user add column student_id bigint null;

create unique index uk_auth_user_student on auth_user (student_id);

update auth_user set student_id = 1 where username = 'student';
update auth_user set student_id = 2 where username = 'sso_user';

-- 资源审核：生成产物先落 DRAFT，审核/发布后才进入推荐池。
-- 历史资源均视为已发布，保持现有演示数据可用。
alter table resources add column status varchar(16) not null default 'PUBLISHED';
alter table resources add column version int not null default 1;

create index idx_resources_status on resources (status);
