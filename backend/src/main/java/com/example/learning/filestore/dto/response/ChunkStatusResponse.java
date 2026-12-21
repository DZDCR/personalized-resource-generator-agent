package com.example.learning.filestore.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 分片上传进度。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChunkStatusResponse {

    private String fileKey;

    private String status;

    private int totalChunks;

    private int uploadedCount;

    private List<Integer> uploadedChunks;

    /** 缺失的分片下标，客户端可据此续传 */
    private List<Integer> missingChunks;

    private Long size;

    private String sha256;
}
