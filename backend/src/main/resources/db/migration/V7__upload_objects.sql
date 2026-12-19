-- 物理对象引用计数表：objectKey 的引用关系不再靠扫描 upload_files 状态推断，
-- 并发删除/秒传复用都在对象行上原子加减，避免“都以为还有别人引用”或“都以为该删”的竞态。
create table upload_objects (
    id bigint not null auto_increment,
    object_key varchar(512) not null comment 'RustFS 对象 key（物理文件唯一标识）',
    bucket varchar(128) null,
    size_bytes bigint null,
    sha256 varchar(64) null,
    ref_count int not null default 0 comment '有效上传记录引用数；0 表示待回收，不可再被复用',
    created_at datetime(6) not null,
    updated_at datetime(6) not null,
    primary key (id),
    unique key uk_upload_objects_object_key (object_key),
    index idx_upload_objects_sha256 (sha256)
) engine=InnoDB default charset=utf8mb4 comment='物理对象引用计数表';

-- 回填存量数据：同一 objectKey 的去重/秒传记录合并为一条对象行，ref_count = 引用记录数
insert into upload_objects (object_key, bucket, size_bytes, sha256, ref_count, created_at, updated_at)
select object_key,
       max(bucket),
       max(size_bytes),
       max(sha256),
       count(*),
       min(created_at),
       now()
from upload_files
where object_key is not null
  and object_key <> ''
  and status <> 'DELETED'
group by object_key;