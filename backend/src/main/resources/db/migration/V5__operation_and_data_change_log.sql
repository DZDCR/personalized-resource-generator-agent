-- 日志系统完善：持久化操作日志（AOP 切面写入）+ 数据变更日志（支持按日志恢复数据）。

-- ---------- 持久化操作日志 ----------
create table sys_operation_log (
    id bigint not null auto_increment,
    trace_id varchar(64) null,
    username varchar(64) null,
    module varchar(64) null,
    action varchar(128) null,
    description varchar(255) null,
    http_method varchar(16) null,
    request_uri varchar(512) null,
    request_params longtext null,
    result_code varchar(32) null,
    result_message varchar(500) null,
    success bit not null default 1,
    error_message longtext null,
    exception_type varchar(128) null,
    cost_ms bigint null,
    client_ip varchar(64) null,
    created_at datetime(6) not null,
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_sys_op_log_created on sys_operation_log (created_at);
create index idx_sys_op_log_user on sys_operation_log (username);
create index idx_sys_op_log_trace on sys_operation_log (trace_id);

-- ---------- 数据变更日志（记录变更前后字段，用于恢复） ----------
create table data_change_log (
    id bigint not null auto_increment,
    trace_id varchar(64) null,
    table_name varchar(64) not null,
    row_id varchar(64) not null,
    operation varchar(16) not null,
    before_json longtext null,
    after_json longtext null,
    summary varchar(255) null,
    operator varchar(64) null,
    restored bit not null default 0,
    restored_at datetime(6) null,
    restored_by varchar(64) null,
    created_at datetime(6) not null,
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_data_change_row on data_change_log (table_name, row_id);
create index idx_data_change_created on data_change_log (created_at);