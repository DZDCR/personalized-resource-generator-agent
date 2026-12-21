-- 秒传与去重：upload_files 增加整文件内容哈希与查询索引。
-- 旧记录 sha256 为空，不参与秒传命中，不影响现有上传/列表/下载逻辑。
alter table upload_files
    add column sha256 varchar(64) null comment '整文件 SHA-256（客户端计算，用于秒传与去重）';

create index idx_upload_files_sha256 on upload_files (sha256);