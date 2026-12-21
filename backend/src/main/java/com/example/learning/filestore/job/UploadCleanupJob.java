package com.example.learning.filestore.job;

import com.example.learning.filestore.config.UploadProperties;
import com.example.learning.filestore.entity.UploadFileEntity;
import com.example.learning.filestore.repository.UploadFileRepository;
import com.example.learning.filestore.service.RustFsStorageService;
import com.example.learning.filestore.service.UploadFileService;
import com.example.learning.filestore.service.UploadObjectService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 残留上传清理：超时仍在 UPLOADING 的记录置 EXPIRED，并让 tusd 清理分片。
 *
 * <p>未完成的 S3 Multipart 上传，分片会一直占空间且不在对象列表里；存储侧另有
 * 生命周期规则兜底，本任务停摆也不会留下永久分片。
 * 并发安全靠 {@code status = UPLOADING} 的条件更新，多实例只有一个生效。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UploadCleanupJob {

    /** 单次最多处理几批，避免长时间停机后积压过多导致一次跑太久。 */
    private static final int MAX_ROUNDS = 5;

    private final UploadFileRepository repository;
    private final UploadFileService uploadFileService;
    private final RustFsStorageService storageService;
    private final UploadObjectService objectService;
    private final UploadProperties properties;

    @Scheduled(cron = "${app.upload.cleanup.cron:0 17 3 * * ?}")
    public void purgeStaleUploads() {
        UploadProperties.Cleanup config = properties.getCleanup();
        if (!config.isEnabled()) {
            log.debug("残留上传清理已关闭（app.upload.cleanup.enabled=false）");
            return;
        }

        Instant threshold = Instant.now().minus(Duration.ofHours(config.getUploadingTtlHours()));
        int batchSize = Math.max(1, config.getBatchSize());
        int totalExpired = 0;
        int scanned = 0;

        for (int round = 0; round < MAX_ROUNDS; round++) {
            List<UploadFileEntity> batch = repository.findByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(
                    UploadFileEntity.UploadStatus.UPLOADING, threshold, PageRequest.of(0, batchSize));
            if (batch.isEmpty()) {
                break;
            }
            scanned += batch.size();
            int expired = 0;
            for (UploadFileEntity entity : batch) {
                if (purgeOne(entity)) {
                    expired++;
                }
            }
            totalExpired += expired;
            if (batch.size() < batchSize) {
                break;
            }
        }

        if (scanned > 0) {
            log.info("残留上传清理完成：扫描 {} 条，回收 {} 条（门槛 {} 小时）",
                    scanned, totalExpired, config.getUploadingTtlHours());
        }

        // 延迟 GC：删除时物理对象没删成功（或并发归零遗留）的零引用对象行，这里重试回收
        int totalPurged = 0;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            int purged = objectService.purgeZeroRefObjects(batchSize);
            totalPurged += purged;
            if (purged < batchSize) {
                break;
            }
        }
        if (totalPurged > 0) {
            log.info("延迟回收零引用物理对象 {} 个", totalPurged);
        }
    }

    /** 回收单条：先让 tusd 清分片，再推进状态。 */
    private boolean purgeOne(UploadFileEntity entity) {
        String uploadId = entity.getUploadId();
        try {
            storageService.terminate(uploadId);
        } catch (Exception ex) {
            // tusd 里已没有这个 upload（404）是常见情况：可能早被 post-terminate 清掉了，
            // 此时只需确保对象本体也不残留，然后照常推进状态。
            log.debug("tusd 终止未成功，尝试直接清理对象 uploadId={}: {}", uploadId, ex.getMessage());
            try {
                storageService.deleteObject(entity.getBucket(), entity.getObjectKey());
            } catch (Exception inner) {
                log.warn("清理对象失败，仍推进状态 uploadId={}: {}", uploadId, inner.getMessage());
            }
        }

        boolean expired = uploadFileService.expireIfStillUploading(uploadId);
        if (!expired) {
            // 扫描到处理之间被 post-finish 改成 COMPLETED，属正常竞态，绝不覆盖
            log.info("跳过已变更状态的上传 uploadId={}", uploadId);
            return false;
        }
        log.info("已回收超时未续传的上传 uploadId={} studentId={} createdAt={}",
                uploadId, entity.getStudentId(), entity.getCreatedAt());
        return true;
    }
}
