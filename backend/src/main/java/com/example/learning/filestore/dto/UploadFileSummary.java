package com.example.learning.filestore.dto;

import java.time.Instant;

/**
 * 已上传文件（对外视图）。
 *
 * <p>不带下载地址：客户端按 id 自己拼 {@code /api/upload/files/{id}/download}，
 * 后端再回一份只会让两处容易改岔。
 */
public record UploadFileSummary(
        Long id,
        String uploadId,
        String fileName,
        String contentType,
        Long sizeBytes,
        String status,
        Instant createdAt,
        Instant finishedAt
) {
}
