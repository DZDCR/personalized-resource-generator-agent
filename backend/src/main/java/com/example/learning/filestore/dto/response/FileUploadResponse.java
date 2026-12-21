package com.example.learning.filestore.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 文件上传结果。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FileUploadResponse {

    private Long id;

    private String fileKey;

    private String originalName;

    private Long size;

    private String sha256;

    private String status;

    private String storagePath;
}
