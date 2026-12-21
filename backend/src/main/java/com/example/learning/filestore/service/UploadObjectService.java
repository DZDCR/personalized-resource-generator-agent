package com.example.learning.filestore.service;

import com.example.learning.filestore.entity.UploadFileEntity;
import com.example.learning.filestore.repository.UploadFileRepository;
import com.example.learning.filestore.repository.UploadObjectRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 物理对象生命周期：登记、申请引用、释放引用与延迟回收。
 *
 * <p>引用关系以 upload_objects 表为准，不再扫描 upload_files 的状态；
 * upload_files 只保留历史记录。删除时对象引用归零只是标记待回收，
 * 物理对象删除成功后才删除对象行，删除失败的行由清理任务重试。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadObjectService {

    private final UploadObjectRepository objectRepository;
    private final UploadFileRepository fileRepository;
    private final RustFsStorageService storageService;

    /** 新对象写入完成后登记（ref_count = 1）。 */
    public void registerNew(String bucket, String objectKey, Long sizeBytes, String sha256) {
        if (objectKey == null || objectKey.isBlank()) {
            return;
        }
        objectRepository.registerNew(bucket, objectKey, sizeBytes, sha256);
    }

    /** 复用已有对象前申请一个引用；对象行不存在或引用已归零（待回收）时返回 false。 */
    public boolean acquire(String objectKey) {
        return objectKey != null && !objectKey.isBlank() && objectRepository.acquireExisting(objectKey);
    }

    /** 一条记录被逻辑删除后释放引用，归零时删除物理对象并清理对象行。 */
    public void release(String bucket, String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return;
        }
        objectRepository.release(objectKey);
        Integer refCount = objectRepository.findRefCount(objectKey);
        if (refCount == null) {
            // 兼容历史/异常数据：对象行缺失时退回按 upload_files 计数，避免误删共享对象
            long remaining = fileRepository.countByObjectKeyAndStatusNot(
                    objectKey, UploadFileEntity.UploadStatus.DELETED);
            if (remaining == 0) {
                deletePhysicalQuietly(bucket, objectKey);
            }
            return;
        }
        if (refCount > 0) {
            log.info("对象仍被引用，仅释放引用 objectKey={} 剩余引用={}", objectKey, refCount);
            return;
        }
        // 引用归零：对象行保留为 ref_count=0（不可再被 acquire），删完物理对象再删行；
        // 删除失败时保留该行，由清理任务延迟重试，不会漏删也不会被复用。
        if (deletePhysicalQuietly(bucket, objectKey)) {
            objectRepository.removeZeroRefRow(objectKey);
        }
    }

    /** 清理任务用：重试删除所有 ref_count = 0 的物理对象。 */
    public int purgeZeroRefObjects(int batchSize) {
        int purged = 0;
        List<UploadObjectRepository.ZeroRefRow> rows = objectRepository.findZeroRef(Math.max(1, batchSize));
        for (UploadObjectRepository.ZeroRefRow row : rows) {
            if (deletePhysicalQuietly(row.bucket(), row.objectKey())) {
                objectRepository.removeZeroRefRow(row.objectKey());
                purged++;
            }
        }
        return purged;
    }

    private boolean deletePhysicalQuietly(String bucket, String objectKey) {
        try {
            storageService.deleteObject(bucket, objectKey);
            return true;
        } catch (RuntimeException ex) {
            log.warn("物理对象删除失败，留待延迟清理 objectKey={}: {}", objectKey, ex.getMessage());
            return false;
        }
    }
}