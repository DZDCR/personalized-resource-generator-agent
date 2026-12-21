package com.example.learning.filestore.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 分片初始化响应。
 * completed=true 表示命中秒传，无需再上传；uploadedChunks 用于断点续传。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChunkInitResponse {

    private String fileKey;

    private boolean completed;

    private int totalChunks;

    private List<Integer> uploadedChunks;
}
