package com.example.learning.filestore.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 批量落库（多条 INSERT 一次提交）。
 *
 * <p>为什么用 JdbcTemplate 而不是 {@code repository.saveAll}：实体主键是
 * {@code GenerationType.IDENTITY}，Hibernate 必须逐条 INSERT 才能拿回自增 id，
 * 批量会被静默降级成 N 条独立语句。这里用一条 prepared statement 插入多行，
 * 才是真正的批量——代价是要手写列名，所以这段 SQL 与实体字段必须一起改。
 *
 * <p>为什么单独成 Bean：事务要生效必须经过代理。放在 {@code BatchUploadService}
 * 里自调用，{@code @Transactional} 会被绕过，一批里前半段插入、后半段失败时
 * 就会留下「有记录没对象」的脏行。
 */
@Repository
@RequiredArgsConstructor
public class UploadFileBatchWriter {

    private static final String INSERT_SQL = """
            insert into upload_files
                (upload_id, student_id, file_name, content_type, size_bytes, offset_bytes,
                 bucket, object_key, storage_type, sha256, status, created_at, updated_at, finished_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    /**
     * 一批记录要么全进，要么全不进。
     * 物理对象引用也在同一事务里维护：新对象登记 ref_count=1，复用对象原子 +1；
     * 复用对象更新不到（不存在或正在回收）时抛异常回滚整批，避免产生指向空对象的记录。
     */
    @Transactional
    public void insertAll(List<BatchRow> rows) {
        Timestamp now = Timestamp.from(Instant.now());
        List<Object[]> args = rows.stream().map(row -> new Object[]{
                "batch-" + row.uploadId(), row.studentId(), row.fileName(), row.contentType(),
                row.size(), row.size(), row.bucket(), row.objectKey(), "batch", row.sha256(), "COMPLETED",
                now, now, now
        }).toList();
        jdbcTemplate.batchUpdate(INSERT_SQL, args);

        for (BatchRow row : rows) {
            if (row.newObject()) {
                jdbcTemplate.update("""
                                insert into upload_objects
                                    (object_key, bucket, size_bytes, sha256, ref_count, created_at, updated_at)
                                values (?, ?, ?, ?, 1, ?, ?)
                                """,
                        row.objectKey(), row.bucket(), row.size(), row.sha256(), now, now);
            } else {
                int updated = jdbcTemplate.update(
                        "update upload_objects set ref_count = ref_count + 1, updated_at = ? "
                                + "where object_key = ? and ref_count > 0",
                        now, row.objectKey());
                if (updated != 1) {
                    throw new IllegalStateException("复用对象不存在或正在回收: " + row.objectKey());
                }
            }
        }
    }

    /**
     * 待落库的一行，对应 upload_files 的列。
     * newObject 只在内存里用：标记这条记录是否对应本次新写入的对象，
     * 落库失败回滚时只删自己写的，不能误删秒传/去重复用来的共享对象。
     */
    public record BatchRow(String uploadId, long studentId, String fileName, String contentType,
                           long size, String bucket, String objectKey, String sha256, boolean newObject) {
    }
}