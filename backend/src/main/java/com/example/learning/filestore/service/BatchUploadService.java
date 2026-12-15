package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.config.UploadProperties;
import com.example.learning.filestore.dto.BatchUploadResponse;
import com.example.learning.filestore.repository.UploadFileBatchWriter;
import com.example.learning.filestore.support.ByteSize;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 小文件批量导入。
 *
 * <p>为什么不复用 tus：tus 每传一个文件至少三次往返（POST 建上传 → PATCH 写数据 →
 * post-finish 落库），传 20 个 1MB 的小文件时，握手开销比数据本身还大。批量导入走
 * 「一次 multipart 请求 + 一次 PUT + 一次批量 INSERT」。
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

        for (MultipartFile file : files) {
            String originalName = file.getOriginalFilename();
            String objectKey = null;
            try {
                String fileName = prepare(file, config);
                String contentType = file.getContentType() == null
                        ? "application/octet-stream" : file.getContentType();
                objectKey = buildObjectKey(studentId, fileName);

                try (InputStream stream = file.getInputStream()) {
                    storageService.putObject(bucket, objectKey, contentType, stream, file.getSize());
                }
                rows.add(new UploadFileBatchWriter.BatchRow(UUID.randomUUID().toString(), studentId,
                        fileName, contentType, file.getSize(), bucket, objectKey));
                items.add(BatchUploadResponse.Item.success(fileName, file.getSize()));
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

        int succeeded = rows.size();
        log.info("批量导入完成 studentId={} 提交 {} 成功 {} 失败 {} 总大小 {}",
                studentId, files.size(), succeeded, items.size() - succeeded, ByteSize.format(totalSize));
        return new BatchUploadResponse(files.size(), succeeded, items.size() - succeeded, items);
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
     * 的假数据，列表里能看到却下载不了。落库失败时事务回滚，再把已写入的对象删掉。
     */
    private void persist(List<UploadFileBatchWriter.BatchRow> rows) {
        try {
            long start = System.nanoTime();
            batchWriter.insertAll(rows);
            log.info("批量落库 {} 条，耗时 {} ms", rows.size(), (System.nanoTime() - start) / 1_000_000);
        } catch (Exception ex) {
            log.error("批量落库失败，回滚已写入的 {} 个对象", rows.size(), ex);
            for (UploadFileBatchWriter.BatchRow row : rows) {
                discardQuietly(row.bucket(), row.objectKey());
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
}