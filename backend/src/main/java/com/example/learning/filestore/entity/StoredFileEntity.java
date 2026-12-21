package com.example.learning.filestore.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * 文件元数据表：记录小文件批量上传与大文件分片上传的最终文件。
 */
@Data
@Entity
@Table(name = "sys_file",
        uniqueConstraints = @UniqueConstraint(name = "uk_sys_file_key", columnNames = "file_key"),
        indexes = {
                @Index(name = "idx_sys_file_sha256", columnList = "sha256"),
                @Index(name = "idx_sys_file_status", columnList = "status")
        })
public class StoredFileEntity {

    public enum Status {
        /** 分片上传中，可断点续传 */
        UPLOADING,
        /** 后台重组中 */
        MERGING,
        /** 已完成 */
        COMPLETED,
        /** 重组失败 */
        FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 上传会话标识，客户端用于续传 */
    @Column(name = "file_key", nullable = false, length = 64)
    private String fileKey;

    @Column(nullable = false, length = 255)
    private String originalName;

    @Column(length = 128)
    private String contentType;

    @Column(nullable = false)
    private Long size;

    /** 整个文件的 SHA-256（客户端可预先计算，用于秒传与完整性校验） */
    @Column(length = 64)
    private String sha256;

    /** 分片总数，小文件为 1 */
    @Column(nullable = false)
    private Integer totalChunks;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    /** 相对 storage-root 的路径，如 files/202610/xxx.pdf */
    @Column(length = 512)
    private String storagePath;

    /** 上传者（学员/用户 id） */
    private Long ownerId;

    private Instant createdAt;

    private Instant completedAt;
}
