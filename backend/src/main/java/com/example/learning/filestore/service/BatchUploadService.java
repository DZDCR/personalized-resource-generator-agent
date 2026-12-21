package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.config.UploadProperties;
import com.example.learning.filestore.dto.BatchUploadResponse;
import com.example.learning.filestore.entity.UploadFileEntity;
import com.example.learning.filestore.repository.UploadFileBatchWriter;
import com.example.learning.filestore.repository.UploadFileRepository;
import com.example.learning.filestore.repository.UploadObjectRepository;
import com.example.learning.filestore.support.ByteSize;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 小文件批量导入。
 *
 * <p>为什么不复用 tus：tus 每传一个文件至少三次往返（POST 建上传 → PATCH 写数据 →
 * post-finish 落库），传 20 个 1MB 的小文件时，握手开销比数据本身还大。批量导入走
 * 「一次 multipart 请求 + 一次 PUT + 一次批量 INSERT」。
 *
 * <p>重复语义与 /api/upload/check 保持一致：同一学生同内容采用幂等语义，
 * 已有大小一致的有效记录就直接返回成功、不新增行也不重复上传；
 * 不同学生同内容则复用同一个物理对象（upload_objects 引用 +1）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BatchUploadService {

    /** 与 tusd 的 -s3-object-prefix 同前缀，生命周期规则才能一并覆盖。 */
    private static final String BATCH_DIR = "batch/";

    private final RustFsStorageService storageService;
    private final UploadFileBatchWriter batchWriter;
    private final UploadPolicy policy;
    private final UploadProperties properties;
    private final UploadFileRepository uploadFileRepository;
    private final UploadObjectRepository uploadObjectRepository;

    /**
     * 批量写入。
     *
     * @param files     多部分表单里的文件
     * @param studentId 归属学生，来自登录态
     */
    public BatchUploadResponse upload(List<MultipartFile> files, long studentId) {
        UploadProperties.Batch config = properties.getBatch();
        if (files == null || files.isEmpty()) {
            throw new BizException(400, "没有收到文件");
        }
        if (files.size() > config.getMaxFiles()) {
            throw new BizException(400, "单次最多导入 " + config.getMaxFiles() + " 个文件");
        }
        long totalSize = files.stream().mapToLong(MultipartFile::getSize).sum();
        if (totalSize > config.getMaxTotalSize()) {
            throw new BizException(413, "单次总大小超过上限 " + ByteSize.format(config.getMaxTotalSize())
                    + "，请分批导入");
        }

        String bucket = properties.getStorage().getBucket();
        List<BatchUploadResponse.Item> items = new ArrayList<>();
        List<UploadFileBatchWriter.BatchRow> rows = new ArrayList<>();
        // 同批次内存去重：同一请求里学生固定，同 sha256 视为同内容，只保留第一条
        Set<String> processedShas = new HashSet<>();

        for (MultipartFile file : files) {
            String originalName = file.getOriginalFilename();
            String objectKey = null;
            try {
                String fileName = prepare(file, config);
                String contentType = file.getContentType() == null
                        ? "application/octet-stream" : file.getContentType();
                long size = file.getSize();
                // 秒传与去重的依据：算一遍 SHA-256 写入记录，后续同内容文件可直接秒传命中
                String sha256 = sha256Of(file);

                // 同一学生同内容：幂等成功，不新增记录也不重复写对象
                if (processedShas.contains(sha256) || findOwnExisting(studentId, sha256, size) != null) {
                    processedShas.add(sha256);
                    items.add(BatchUploadResponse.Item.success(fileName, size));
                    continue;
                }

                // 去重：其他学生已有同内容有效对象（SQL 层过滤 objectKey 非空）且对象可复用 → 共享对象
                UploadFileEntity source = uploadFileRepository
                        .findFirstBySha256AndStatusAndObjectKeyIsNotNullOrderByIdAsc(
                                sha256, UploadFileEntity.UploadStatus.COMPLETED)
                        .filter(e -> e.getSizeBytes() != null && e.getSizeBytes() == size)
                        .filter(e -> uploadObjectRepository.isActive(e.getObjectKey()))
                        .orElse(null);
                if (source != null) {
                    rows.add(new UploadFileBatchWriter.BatchRow(UUID.randomUUID().toString(), studentId,
                            fileName, contentType, size, source.getBucket(), source.getObjectKey(),
                            sha256, false));
                    processedShas.add(sha256);
                    items.add(BatchUploadResponse.Item.success(fileName, size));
                    continue;
                }

                objectKey = buildObjectKey(studentId, fileName);
                try (InputStream stream = file.getInputStream()) {
                    storageService.putObject(bucket, objectKey, contentType, stream, size);
                }
                rows.add(new UploadFileBatchWriter.BatchRow(UUID.randomUUID().toString(), studentId,
                        fileName, contentType, size, bucket, objectKey, sha256, true));
                processedShas.add(sha256);
                items.add(BatchUploadResponse.Item.success(fileName, size));
            } catch (BizException ex) {
                items.add(BatchUploadResponse.Item.failure(originalName, ex.getMessage()));
            } catch (Exception ex) {
                log.warn("批量写入对象失败 file={}: {}", originalName, ex.getMessage());
                // PUT 可能在写出部分字节后才失败，留下一个不完整对象；这里补删，避免孤儿
                discardQuietly(bucket, objectKey);
                items.add(BatchUploadResponse.Item.failure(originalName, "写入对象存储失败"));
            }
        }

        if (!rows.isEmpty()) {
            persist(rows);
        }

        int succeeded = (int) items.stream().filter(item -> item.success()).count();
        log.info("批量导入完成 studentId={} 提交 {} 成功 {} 失败 {} 总大小 {}",
                studentId, files.size(), succeeded, items.size() - succeeded, ByteSize.format(totalSize));
        return new BatchUploadResponse(files.size(), succeeded, items.size() - succeeded, items);
    }

    /** 学生本人是否已有同内容、大小一致的有效记录（幂等口径）。 */
    private UploadFileEntity findOwnExisting(long studentId, String sha256, long size) {
        return uploadFileRepository
                .findFirstByStudentIdAndSha256AndStatusAndObjectKeyIsNotNullOrderByIdAsc(
                        studentId, sha256, UploadFileEntity.UploadStatus.COMPLETED)
                .filter(e -> e.getSizeBytes() != null && e.getSizeBytes() == size)
                .orElse(null);
    }

    /** 单文件校验：大小、文件名、扩展名。规则与 tus 路径共用同一套。 */
    private String prepare(MultipartFile file, UploadProperties.Batch config) {
        if (file.isEmpty()) {
            throw new BizException(400, "文件内容为空");
        }
        if (file.getSize() > config.getMaxFileSize()) {
            throw new BizException(413, "超过单文件上限 " + ByteSize.format(config.getMaxFileSize())
                    + "，大文件请使用分片上传");
        }
        String fileName = policy.sanitizeFileName(file.getOriginalFilename());
        policy.validateExtension(fileName);
        return fileName;
    }

    /**
     * 批量落库。
     *
     * <p>写对象在前、落库在后：反过来的话，INSERT 成功而 PUT 失败会留下一条「有记录没文件」
     * 的假数据，列表里能看到却下载不了。落库失败时事务回滚，再把本次新写入的对象删掉。
     */
    private void persist(List<UploadFileBatchWriter.BatchRow> rows) {
        try {
            long start = System.nanoTime();
            batchWriter.insertAll(rows);
            log.info("批量落库 {} 条，耗时 {} ms", rows.size(), (System.nanoTime() - start) / 1_000_000);
        } catch (Exception ex) {
            long written = rows.stream().filter(UploadFileBatchWriter.BatchRow::newObject).count();
            log.error("批量落库失败，回滚本次新写入的 {} 个对象", written, ex);
            for (UploadFileBatchWriter.BatchRow row : rows) {
                if (row.newObject()) {
                    discardQuietly(row.bucket(), row.objectKey());
                }
            }
            throw new BizException(500, "批量保存失败，请重试");
        }
    }

    /** 尽力删对象：失败只记日志，不能盖掉真正的业务异常。 */
    private void discardQuietly(String bucket, String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return;
        }
        try {
            storageService.deleteObject(bucket, objectKey);
        } catch (Exception ex) {
            log.warn("清理对象失败 key={}: {}", objectKey, ex.getMessage());
        }
    }

    private String buildObjectKey(long studentId, String fileName) {
        int dot = fileName.lastIndexOf('.');
        String ext = (dot >= 0 && dot < fileName.length() - 1)
                ? fileName.substring(dot).toLowerCase(Locale.ROOT) : "";
        return properties.getStorage().objectKeyPrefix() + BATCH_DIR + studentId + "/" + UUID.randomUUID() + ext;
    }

    /** 计算小文件 SHA-256（批量通道单文件 ≤10MB，直接流式读一遍）。 */
    private String sha256Of(MultipartFile file) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = file.getInputStream()) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        } catch (Exception ex) {
            throw new BizException(400, "读取文件失败: " + ex.getMessage());
        }
    }
}