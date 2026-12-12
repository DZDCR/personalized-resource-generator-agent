-- ============================================================
-- 作业3：文件存储表设计
-- 目标数据库：PostgreSQL 16
-- 小文件：一次请求批量写入，直接生成 COMPLETED 记录（total_chunks=1）
-- 大文件：init 创建 UPLOADING 记录 → 逐片上传 → 全部分片到齐后后台重组
-- ============================================================

-- 1. 文件元数据表
CREATE TABLE IF NOT EXISTS sys_file (
    id             BIGSERIAL PRIMARY KEY,
    file_key       VARCHAR(64) NOT NULL,
    original_name  VARCHAR(255) NOT NULL,
    content_type   VARCHAR(128),
    size           BIGINT NOT NULL,
    sha256         VARCHAR(64),
    total_chunks   INTEGER NOT NULL,
    status         VARCHAR(16) NOT NULL,
    storage_path   VARCHAR(512),
    owner_id       BIGINT,
    created_at     TIMESTAMP,
    completed_at   TIMESTAMP,
    CONSTRAINT uk_sys_file_key UNIQUE (file_key)
);
CREATE INDEX IF NOT EXISTS idx_sys_file_sha256 ON sys_file (sha256);
CREATE INDEX IF NOT EXISTS idx_sys_file_status ON sys_file (status);
COMMENT ON TABLE sys_file IS '文件元数据表；status=UPLOADING/MERGING/COMPLETED/FAILED';
COMMENT ON COLUMN sys_file.file_key IS '上传会话标识，客户端用于断点续传';
COMMENT ON COLUMN sys_file.sha256 IS '整文件 SHA-256，用于秒传与重组完整性校验';
COMMENT ON COLUMN sys_file.storage_path IS '相对 storage-root 的路径，如 files/202610/xxx.pdf';

-- 2. 分片记录表
CREATE TABLE IF NOT EXISTS sys_file_chunk (
    id           BIGSERIAL PRIMARY KEY,
    file_id      BIGINT NOT NULL,
    chunk_index  INTEGER NOT NULL,
    size         BIGINT NOT NULL,
    sha256       VARCHAR(64),
    created_at   TIMESTAMP,
    CONSTRAINT uk_sys_file_chunk UNIQUE (file_id, chunk_index)
);
CREATE INDEX IF NOT EXISTS idx_sys_file_chunk_file ON sys_file_chunk (file_id);
COMMENT ON TABLE sys_file_chunk IS '分片记录表；(file_id, chunk_index) 唯一保证分片幂等';
