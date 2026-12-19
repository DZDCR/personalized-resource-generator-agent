package com.example.learning.filestore.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 物理对象表 upload_objects 的原子操作。
 *
 * <p>引用计数全部交给 SQL 的 WHERE 条件判断，不采用“先查后改”：
 * <ul>
 *   <li>复用对象只能 {@code ref_count > 0} 时 +1；</li>
 *   <li>释放只对 {@code ref_count > 0} 的行 -1；</li>
 *   <li>归零后对象行先保留（不可再被复用），物理对象删除成功后再删除该行；</li>
 *   <li>删除失败的行留给清理任务延迟重试（延迟 GC）。</li>
 * </ul>
 */
@Repository
@RequiredArgsConstructor
public class UploadObjectRepository {

    private final JdbcTemplate jdbcTemplate;

    /** 新上传/新批量写入的对象：第一次登记，ref_count = 1。objectKey 是本次新生成的唯一 key。 */
    public void registerNew(String bucket, String objectKey, Long sizeBytes, String sha256) {
        Timestamp now = Timestamp.from(Instant.now());
        jdbcTemplate.update("""
                        insert into upload_objects
                            (object_key, bucket, size_bytes, sha256, ref_count, created_at, updated_at)
                        values (?, ?, ?, ?, 1, ?, ?)
                        """,
                objectKey, bucket, sizeBytes, sha256, now, now);
    }

    /** 复用已有对象：仅 ref_count > 0 时原子 +1；返回 false 表示对象不存在或正在回收。 */
    public boolean acquireExisting(String objectKey) {
        int updated = jdbcTemplate.update(
                "update upload_objects set ref_count = ref_count + 1, updated_at = ? "
                        + "where object_key = ? and ref_count > 0",
                Timestamp.from(Instant.now()), objectKey);
        return updated == 1;
    }

    /** 释放一次引用；只有 ref_count > 0 的行会被扣减，返回受影响行数。 */
    public int release(String objectKey) {
        return jdbcTemplate.update(
                "update upload_objects set ref_count = ref_count - 1, updated_at = ? "
                        + "where object_key = ? and ref_count > 0",
                Timestamp.from(Instant.now()), objectKey);
    }

    /** 查询当前引用数；对象行不存在时返回 null。 */
    public Integer findRefCount(String objectKey) {
        try {
            return jdbcTemplate.queryForObject(
                    "select ref_count from upload_objects where object_key = ?",
                    Integer.class, objectKey);
        } catch (EmptyResultDataAccessException ex) {
            return null;
        }
    }

    /** 对象仍可被复用（行存在且 ref_count > 0）。 */
    public boolean isActive(String objectKey) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from upload_objects where object_key = ? and ref_count > 0",
                Integer.class, objectKey);
        return count != null && count > 0;
    }

    /**
     * 删除引用已归零的对象行。
     * 物理对象删除成功后才调用；并发场景下多个删除方可能都执行到这里，SQL 条件保证只有
     * ref_count 仍为 0 的行会被删掉。
     */
    public int removeZeroRefRow(String objectKey) {
        return jdbcTemplate.update(
                "delete from upload_objects where object_key = ? and ref_count = 0", objectKey);
    }

    /** 延迟 GC：找出引用归零但物理对象还没删掉的行。 */
    public List<ZeroRefRow> findZeroRef(int limit) {
        return jdbcTemplate.query(
                "select object_key, bucket from upload_objects where ref_count = 0 "
                        + "order by updated_at asc limit ?",
                (rs, rowNum) -> new ZeroRefRow(rs.getString("object_key"), rs.getString("bucket")),
                limit);
    }

    /** 待回收对象行。 */
    public record ZeroRefRow(String objectKey, String bucket) {
    }
}