package com.example.learning.filestore.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 分片上传初始化请求。
 * sha256 可选：提供后支持秒传，并在重组完成后校验文件完整性。
 */
@Data
public class ChunkInitRequest {

    @NotBlank
    private String fileName;

    @Positive
    private long fileSize;

    @Positive
    private int totalChunks;

    private String sha256;

    private Long ownerId;
}
