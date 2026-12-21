package com.example.learning.filestore.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * 分片记录表：每个已成功落盘的分片一行。
 * (file_id, chunk_index) 联合唯一，保证分片幂等写入。
 */
@Data
@Entity
@Table(name = "sys_file_chunk",
        uniqueConstraints = @UniqueConstraint(name = "uk_sys_file_chunk", columnNames = {"file_id", "chunk_index"}),
        indexes = @Index(name = "idx_sys_file_chunk_file", columnList = "file_id"))
public class FileChunkEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "file_id", nullable = false)
    private Long fileId;

    @Column(name = "chunk_index", nullable = false)
    private Integer chunkIndex;

    @Column(nullable = false)
    private Long size;

    @Column(length = 64)
    private String sha256;

    private Instant createdAt;
}
