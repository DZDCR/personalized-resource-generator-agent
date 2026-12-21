package com.example.learning.filestore.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * tusd post-finish 后的异步完整性校验：不信任客户端声明的 sha256，
 * 回读 RustFS 中的真实对象重算 SHA-256，再决定记录是 COMPLETED 还是 CORRUPT。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadObjectVerifyService {

    private static final int MAX_ATTEMPTS = 3;

    private final RustFsStorageService storageService;
    private final UploadFileService uploadFileService;

    /**
     * 异步校验对象内容。
     *
     * @param uploadId        上传记录的业务 uploadId（tusd 的 ID）
     * @param expectedSha256  客户端声明并随元数据落库的哈希
     */
    @Async
    public void verifyAsync(String uploadId, String bucket, String objectKey,
                            String expectedSha256, Long sizeBytes) {
        try {
            String actual = sha256ObjectWithRetry(bucket, objectKey);
            if (expectedSha256.equalsIgnoreCase(actual)) {
                boolean completed = uploadFileService.completeAfterVerify(
                        uploadId, bucket, objectKey, sizeBytes, expectedSha256);
                if (completed) {
                    log.info("对象 SHA-256 校验通过 uploadId={} objectKey={}", uploadId, objectKey);
                } else {
                    // 校验期间记录被删除/取消：对象不再有业务引用，尽力清理
                    log.info("对象校验通过但记录已不在 VERIFYING 状态，清理对象 uploadId={}", uploadId);
                    cleanupObjectQuietly(bucket, objectKey, uploadId);
                }
            } else {
                log.error("对象 SHA-256 校验失败 uploadId={} objectKey={} expected={} actual={}",
                        uploadId, objectKey, expectedSha256, actual);
                markCorruptAndCleanup(uploadId, bucket, objectKey);
            }
        } catch (Exception ex) {
            log.error("对象 SHA-256 校验异常 uploadId={} objectKey={}", uploadId, objectKey, ex);
            markCorruptAndCleanup(uploadId, bucket, objectKey);
        }
    }

    private void markCorruptAndCleanup(String uploadId, String bucket, String objectKey) {
        boolean marked = uploadFileService.markCorrupt(uploadId);
        if (marked) {
            log.warn("上传记录已标记 CORRUPT uploadId={}", uploadId);
        }
        // 内容不符合预期（或对象不可读），任何有效记录都不应再引用它，尽力清理避免孤儿对象
        cleanupObjectQuietly(bucket, objectKey, uploadId);
    }

    private String sha256ObjectWithRetry(String bucket, String objectKey) throws Exception {
        Exception last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return computeSha256(bucket, objectKey);
            } catch (Exception ex) {
                last = ex;
                if (attempt < MAX_ATTEMPTS) {
                    try {
                        Thread.sleep(500L * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw ie;
                    }
                }
            }
        }
        throw last == null ? new IllegalStateException("校验失败") : last;
    }

    private String computeSha256(String bucket, String objectKey) throws Exception {
        MessageDigest digest = newSha256();
        try (InputStream in = storageService.openObject(bucket, objectKey, null)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private void cleanupObjectQuietly(String bucket, String objectKey, String uploadId) {
        try {
            storageService.deleteObject(bucket, objectKey);
        } catch (Exception ex) {
            log.warn("清理校验失败对象失败 uploadId={} objectKey={}: {}", uploadId, objectKey, ex.getMessage());
        }
    }
}