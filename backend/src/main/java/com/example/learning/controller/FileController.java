package com.example.learning.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.logging.aop.OperationLog;
import com.example.learning.common.BizException;
import com.example.learning.dto.request.ChunkInitRequest;
import com.example.learning.dto.response.ChunkInitResponse;
import com.example.learning.dto.response.ChunkStatusResponse;
import com.example.learning.dto.response.FileUploadResponse;
import com.example.learning.entity.StoredFileEntity;
import com.example.learning.service.FileStorageService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 文件存储接口。
 * 小文件批量写入：POST /api/files/batch
 * 大文件分片上传：init → uploadChunk → status → (自动/手动) merge → download
 */
@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

    private final FileStorageService fileStorageService;

    /** 小文件批量上传：一次请求提交多个文件。 */
    @PostMapping("/batch")
    @OperationLog(module = "文件管理", action = "批量上传小文件")
    public ApiResult<List<FileUploadResponse>> batchUpload(
            @RequestParam("files") MultipartFile[] files,
            @RequestParam(required = false) Long ownerId) {
        return ApiResult.success(fileStorageService.batchUpload(files, ownerId));
    }

    /** 初始化分片上传；返回 fileKey 与已上传分片（支持秒传/续传）。 */
    @PostMapping("/chunk/init")
    @OperationLog(module = "文件管理", action = "初始化分片上传")
    public ApiResult<ChunkInitResponse> initChunkUpload(@Valid @RequestBody ChunkInitRequest request) {
        return ApiResult.success(fileStorageService.initChunkUpload(request));
    }

    /** 上传单个分片。 */
    @PostMapping("/chunk/{fileKey}/{chunkIndex}")
    @OperationLog(module = "文件管理", action = "上传分片")
    public ApiResult<ChunkStatusResponse> uploadChunk(@PathVariable String fileKey,
                                                      @PathVariable int chunkIndex,
                                                      @RequestParam("chunk") MultipartFile chunk) {
        return ApiResult.success(fileStorageService.uploadChunk(fileKey, chunkIndex, chunk));
    }

    /** 查询上传进度与缺失分片，用于断点续传。 */
    @GetMapping("/chunk/{fileKey}/status")
    public ApiResult<ChunkStatusResponse> chunkStatus(@PathVariable String fileKey) {
        return ApiResult.success(fileStorageService.status(fileKey));
    }

    /** 手动触发后台重组（全部分片到齐后会自动触发，此接口用于客户端兜底）。 */
    @PostMapping("/chunk/{fileKey}/merge")
    @OperationLog(module = "文件管理", action = "合并分片")
    public ApiResult<ChunkStatusResponse> merge(@PathVariable String fileKey) {
        return ApiResult.success(fileStorageService.merge(fileKey));
    }

    /** 查询文件元数据。 */
    @GetMapping("/{fileKey}")
    public ApiResult<StoredFileEntity> metadata(@PathVariable String fileKey) {
        return ApiResult.success(fileStorageService.metadata(fileKey));
    }

    /** 下载已完成文件。 */
    @GetMapping("/{fileKey}/download")
    public ResponseEntity<Resource> download(@PathVariable String fileKey) {
        StoredFileEntity file = fileStorageService.requireCompleted(fileKey);
        Path path = fileStorageService.physicalPath(file);
        if (!Files.exists(path)) {
            throw BizException.notFound("文件实体");
        }
        try {
            String encodedName = URLEncoder.encode(file.getOriginalName(), StandardCharsets.UTF_8)
                    .replace("+", "%20");
            MediaType mediaType = file.getContentType() == null
                    ? MediaType.APPLICATION_OCTET_STREAM
                    : MediaType.parseMediaType(file.getContentType());
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName)
                    .contentType(mediaType)
                    .contentLength(Files.size(path))
                    .body(new FileSystemResource(path));
        } catch (IOException e) {
            throw new BizException(500, "读取文件失败: " + e.getMessage());
        }
    }
}
