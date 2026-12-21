package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.dto.UploadCheckResponse;
import com.example.learning.filestore.dto.UploadFileSummary;
import com.example.learning.filestore.entity.UploadFileEntity;
import com.example.learning.filestore.repository.UploadFileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 上传记录的业务操作：列表、按归属查询、删除、超时回收、校验完成后的状态推进。
 *
 * <p>文件字节不经过这里（由 nginx → tusd → RustFS 完成），下载语义在
 * {@link UploadDownloadService}，tusd 回调在 {@link UploadHookService}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadFileService {

    private final UploadFileRepository repository;
    private final RustFsStorageService storageService;
    private final UploadObjectService objectService;

    public List<UploadFileSummary> listByStudent(Long studentId) {
        // 列表是「已上传文件」，只展示可下载的完成项：
        // UPLOADING 是断点未续完的残留（续传靠前端 tus uploadUrl，不在列表里操作），
        // VERIFYING 还在异步校验对象内容，CORRUPT 校验失败，DELETED 业务已删除，
        // TERMINATED 客户端中途取消，均无可用对象。
        // 状态过滤下推到 SQL，避免把该学生的全部历史记录取回内存再筛。
        return repository
                .findByStudentIdAndStatusOrderByCreatedAtDesc(studentId, UploadFileEntity.UploadStatus.COMPLETED)
                .stream()
                .map(this::toSummary)
                .toList();
    }

    /**
     * 删除：已完成的对象按物理对象引用计数删本体，未完成的上传先让 tusd 清分片。
     *
     * <p>不能一律走 tusd DELETE：已完成的上传在 tusd 侧已经没有分片可清，
     * 那个调用只会 404，而 RustFS 里的对象仍然存在——记录标成 DELETED 之后，
     * 这个对象就再没有业务入口能回收了。
     *
     * <p>去重：秒传/批量复用登记的记录与源记录共享同一个 objectKey，
     * 引用计数维护在独立表 upload_objects 上（原子加减），只有最后一条引用
     * 才会删除物理对象；删除失败的行留给清理任务延迟回收。
     *
     * <p>不加事务：内部有外部 HTTP/S3 调用，避免长时间占用数据库连接。
     */
    public void delete(Long id, Long studentId) {
        UploadFileEntity entity = get(id, studentId);
        if (entity.getStatus() == UploadFileEntity.UploadStatus.DELETED) {
            return;
        }

        if (entity.getStatus() == UploadFileEntity.UploadStatus.COMPLETED) {
            // 先把记录置为 DELETED 并落库，再释放对象引用；引用归零才删物理对象
            entity.setStatus(UploadFileEntity.UploadStatus.DELETED);
            entity.setUpdatedAt(Instant.now());
            repository.save(entity);
            objectService.release(entity.getBucket(), entity.getObjectKey());
            return;
        }

        try {
            storageService.terminate(entity.getUploadId());
        } catch (Exception ex) {
            log.warn("tusd 终止失败，改为直接删除对象 uploadId={}: {}", entity.getUploadId(), ex.getMessage());
            storageService.deleteObject(entity.getBucket(), entity.getObjectKey());
        }

        entity.setStatus(UploadFileEntity.UploadStatus.DELETED);
        entity.setUpdatedAt(Instant.now());
        repository.save(entity);
        // 校验期间被并发删除等情况下，对象可能已登记在对象表里，这里补一次引用释放（不存在则忽略）
        objectService.release(entity.getBucket(), entity.getObjectKey());
    }

    /**
     * 秒传第二步：验证挑战证明之后，为当前学生登记一条指向同一物理对象的记录。
     *
     * <p>同一学生同内容采用幂等语义：已有大小一致的有效记录就直接返回旧记录，不新增行。
     * 对象引用在 upload_objects 上原子 +1，失败（对象正在回收/不存在）则按未命中处理。
     */
    @Transactional
    public Optional<UploadCheckResponse> createInstantRecordFromSource(long studentId, String sha, String fileName,
                                                                      String contentType, long size) {
        Optional<UploadFileEntity> own = repository
                .findFirstByStudentIdAndSha256AndStatusAndObjectKeyIsNotNullOrderByIdAsc(
                        studentId, sha, UploadFileEntity.UploadStatus.COMPLETED);
        if (own.isPresent() && (own.get().getSizeBytes() == null || own.get().getSizeBytes() == size)) {
            UploadFileEntity hit = own.get();
            return Optional.of(new UploadCheckResponse(
                    true, hit.getId(), hit.getFileName(), hit.getSizeBytes(), null));
        }

        Optional<UploadFileEntity> sourceOpt = repository
                .findFirstBySha256AndStatusAndObjectKeyIsNotNullOrderByIdAsc(
                        sha, UploadFileEntity.UploadStatus.COMPLETED);
        if (sourceOpt.isEmpty()) {
            return Optional.empty();
        }
        UploadFileEntity origin = sourceOpt.get();
        if (origin.getSizeBytes() == null || origin.getSizeBytes() != size) {
            return Optional.empty();
        }
        // 对象引用原子 +1：ref_count 已归零（待回收）或对象行不存在时拒绝秒传
        if (!objectService.acquire(origin.getObjectKey())) {
            log.info("秒传放弃：物理对象不可复用 sha={} objectKey={}", sha, origin.getObjectKey());
            return Optional.empty();
        }

        Instant now = Instant.now();
        UploadFileEntity entity = new UploadFileEntity();
        // 秒传没有 tusd uploadId，用带前缀的占位值满足唯一约束；状态是 COMPLETED，删除时不会走 tusd
        entity.setUploadId("instant-" + UUID.randomUUID());
        entity.setStudentId(studentId);
        entity.setFileName(fileName);
        entity.setContentType(truncateContentType(contentType, origin.getContentType()));
        entity.setSizeBytes(origin.getSizeBytes());
        entity.setOffsetBytes(origin.getSizeBytes());
        entity.setBucket(origin.getBucket());
        entity.setObjectKey(origin.getObjectKey());
        entity.setStorageType(origin.getStorageType());
        entity.setSha256(sha);
        entity.setStatus(UploadFileEntity.UploadStatus.COMPLETED);
        entity.setCreatedAt(now);
        entity.setFinishedAt(now);
        entity.setUpdatedAt(now);
        repository.save(entity);

        log.info("秒传命中 studentId={} fileId={} sha256={} 复用 objectKey={}",
                studentId, entity.getId(), sha, origin.getObjectKey());
        return Optional.of(new UploadCheckResponse(
                true, entity.getId(), entity.getFileName(), entity.getSizeBytes(), null));
    }

    /**
     * 异步校验通过：VERIFYING → COMPLETED，并在同一事务里登记物理对象引用（ref_count = 1）。
     *
     * @return false 表示记录已不在 VERIFYING（例如校验期间被删除）
     */
    @Transactional
    public boolean completeAfterVerify(String uploadId, String bucket, String objectKey,
                                       Long sizeBytes, String sha256) {
        int updated = repository.updateStatusIfCurrent(uploadId,
                UploadFileEntity.UploadStatus.COMPLETED,
                UploadFileEntity.UploadStatus.VERIFYING,
                Instant.now());
        if (updated == 0) {
            return false;
        }
        objectService.registerNew(bucket, objectKey, sizeBytes, sha256);
        return true;
    }

    /** 异步校验失败：VERIFYING → CORRUPT。 */
    @Transactional
    public boolean markCorrupt(String uploadId) {
        return repository.updateStatusIfCurrent(uploadId,
                UploadFileEntity.UploadStatus.CORRUPT,
                UploadFileEntity.UploadStatus.VERIFYING,
                Instant.now()) > 0;
    }

    private String truncateContentType(String requested, String fallback) {
        String value = requested == null || requested.isBlank() ? fallback : requested.trim();
        if (value == null || value.isBlank()) {
            return "application/octet-stream";
        }
        return value.length() > 160 ? value.substring(0, 160) : value;
    }

    /**
     * 按 id + 归属查询。
     *
     * <p>刻意合并成一次查询而不是「先按 id 取再比对 studentId」：后者会把
     * “文件存在但不属于你”和“文件不存在”区分成两种响应，等于给攻击者
     * 提供了一个遍历 id 探测数据存在的信道。统一返回 404。
     */
    public UploadFileEntity get(Long id, Long studentId) {
        return repository.findByIdAndStudentId(id, studentId)
                .orElseThrow(() -> BizException.notFound("文件"));
    }

    /**
     * 把超时未续传的上传置为 EXPIRED。
     *
     * <p>单独成方法是为了给 {@code @Modifying} 更新划出事务边界：清理任务里
     * 还夹着调 tusd 的外部 HTTP 请求，不能把整段包进事务占用数据库连接。
     *
     * @return true 表示本次推进成功；false 表示状态已被 post-finish 改成 COMPLETED
     */
    @Transactional
    public boolean expireIfStillUploading(String uploadId) {
        return repository.updateStatusIfCurrent(uploadId,
                UploadFileEntity.UploadStatus.EXPIRED,
                UploadFileEntity.UploadStatus.UPLOADING,
                Instant.now()) > 0;
    }

    private UploadFileSummary toSummary(UploadFileEntity entity) {
        // 下载地址由前端按 id 拼（见 api/upload.js），这里不再重复一份，避免两处改动不同步
        return new UploadFileSummary(
                entity.getId(),
                entity.getUploadId(),
                entity.getFileName(),
                entity.getContentType(),
                entity.getSizeBytes(),
                entity.getStatus().name(),
                entity.getCreatedAt(),
                entity.getFinishedAt());
    }
}