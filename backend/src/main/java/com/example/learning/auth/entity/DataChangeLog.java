package com.example.learning.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.Instant;

/**
 * 数据变更日志：记录一次数据库更新操作「变了哪些字段、变更前是什么、变更后是什么」。
 *
 * <p>用途有两个：
 * <ol>
 *   <li>审计：任何一次关键数据变更都能回答「谁改的、从什么改成什么」；</li>
 *   <li>恢复：{@code DataChangeLogService.restore} 按变更前的字段值把记录改回去，
 *       实现「根据日志恢复数据库数据」。</li>
 * </ol>
 *
 * <p>只记录发生变化的列（而不是整行快照），恢复时就不会把后来其他字段的新值覆盖掉。
 */
@Data
@Entity
@Table(name = "data_change_log", indexes = {
        @Index(name = "idx_data_change_row", columnList = "table_name,row_id"),
        @Index(name = "idx_data_change_created", columnList = "created_at")
})
public class DataChangeLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 64)
    private String traceId;

    /** 被修改的数据库表名，例如 resources、auth_user。 */
    @Column(nullable = false, length = 64)
    private String tableName;

    /** 被修改行的主键。 */
    @Column(nullable = false, length = 64)
    private String rowId;

    /** 变更类型：UPDATE（后续可扩展 INSERT / DELETE）。 */
    @Column(nullable = false, length = 16)
    private String operation;

    /** 变更前被修改字段的 JSON，例如 {"status":"APPROVED","version":2}。 */
    @Lob
    private String beforeJson;

    /** 变更后这些字段的值，用于展示与审计。 */
    @Lob
    private String afterJson;

    @Column(length = 255)
    private String summary;

    @Column(length = 64)
    private String operator;

    /** 是否已经执行过恢复，防止同一条日志被重复回滚。 */
    @Column(nullable = false)
    private boolean restored;

    private Instant restoredAt;

    @Column(length = 64)
    private String restoredBy;

    @Column(nullable = false)
    private Instant createdAt;
}