package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.dto.UploadFileSummary;
import com.example.learning.filestore.entity.UploadFileEntity;
import com.example.learning.filestore.repository.UploadFileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 上传记录的业务操作：列表、按归属查询、删除、超时回收。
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

    public List<UploadFileSummary> listByStudent(Long studentId) {
        // 列表是「已上传文件」，只展示可下载的完成项：
        // UPLOADING 是断点未续完的残留（续传靠前端 tus uploadUrl，不在列表里操作），
        // DELETED 业务已删除，TERMINATED 客户端中途取消，均无可用对象。
        // 状态过滤下推到 SQL，避免把该学生的全部历史记录取回内存再筛。
        return repository
                .findByStudentIdAndStatusOrderByCreatedAtDesc(studentId, UploadFileEntity.UploadStatus.COMPLETED)
                .stream()
                .map(this::toSummary)
                .toList();
    }

    /**
     * 删除：已完成的对象直接删本体，未完成的上传先让 tusd 清分片。
     *
     * <p>不能一律走 tusd DELETE：已完成的上传在 tusd 侧已经没有分片可清，
     * 那个调用只会 404，而 RustFS 里的对象仍然存在——记录标成 DELETED 之后，
     * 这个对象就再没有业务入口能回收了。
     *
     * <p>不加事务：内部有外部 HTTP/S3 调用，避免长时间占用数据库连接。
     */
    public void delete(Long id, Long studentId) {
        UploadFileEntity entity = get(id, studentId);
        if (entity.getStatus() == UploadFileEntity.UploadStatus.DELETED) {
            return;
        }

        if (entity.getStatus() == UploadFileEntity.UploadStatus.COMPLETED) {
            storageService.deleteObject(entity.getBucket(), entity.getObjectKey());
        } else {
            try {
                storageService.terminate(entity.getUploadId());
            } catch (Exception ex) {
                log.warn("tusd 终止失败，改为直接删除对象 uploadId={}: {}", entity.getUploadId(), ex.getMessage());
                storageService.deleteObject(entity.getBucket(), entity.getObjectKey());
            }
        }

        entity.setStatus(UploadFileEntity.UploadStatus.DELETED);
        entity.setUpdatedAt(Instant.now());
        repository.save(entity);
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