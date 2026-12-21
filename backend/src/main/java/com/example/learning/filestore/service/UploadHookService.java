package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.config.UploadProperties;
import com.example.learning.filestore.dto.TusdHookRequest;
import com.example.learning.filestore.dto.TusdHookResponse;
import com.example.learning.filestore.entity.UploadFileEntity;
import com.example.learning.filestore.repository.UploadFileRepository;
import com.example.learning.filestore.support.ByteSize;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * tusd Hook 处理：上传前校验、上传记录落库、终态推进。
 *
 * <p>这里只做「校验 + 元数据」，不碰文件字节，也不做下载/列表这类读接口。
 * 从原来的 UploadFileService 拆出来，避免一个类同时承担 hook、下载、清理三件事。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadHookService {

    private final UploadFileRepository repository;
    private final UploadTokenService tokenService;
    private final UploadPolicy policy;
    private final UploadProperties properties;
    private final UploadObjectService objectService;
    private final UploadObjectVerifyService verifyService;

    /**
     * pre-create：tusd 创建上传前的同步校验，失败直接拒绝（客户端收到 4xx）。
     * 通过时改写元数据，剔除凭证等敏感字段。
     */
    public TusdHookResponse preCreate(TusdHookRequest request) {
        TusdHookRequest.Upload upload = requireUpload(request);
        Map<String, String> meta = safeMeta(upload);
        try {
            long studentId = resolveStudentId(meta, request);
            validateSize(upload);
            String fileName = policy.sanitizeFileName(meta.get("filename"));
            policy.validateExtension(fileName);
            // 可选字段：客户端上传前算好的整文件 SHA-256，归一化后随元数据持久化，用于秒传与去重
            String sha256 = normalizeSha(meta.get("sha256"));

            Map<String, String> persisted = new LinkedHashMap<>();
            persisted.put("filename", fileName);
            persisted.put("filetype", Optional.ofNullable(meta.get("filetype"))
                    .filter(v -> !v.isBlank())
                    .orElse("application/octet-stream"));
            persisted.put("studentId", Long.toString(studentId));
            if (sha256 != null) {
                persisted.put("sha256", sha256);
            }
            // 不把 uploadToken 回写：凭证只在本次请求里使用，避免长期留在 tusd 的 .info 中
            return TusdHookResponse.changeMeta(persisted);
        } catch (BizException ex) {
            log.warn("拒绝上传: studentId={} file={} reason={}",
                    meta.get("studentId"), meta.get("filename"), ex.getMessage());
            return TusdHookResponse.reject(normalizeStatus(ex.getCode()), ex.getMessage());
        } catch (Exception ex) {
            log.error("pre-create 处理异常", ex);
            return TusdHookResponse.reject(500, "上传校验失败，请稍后重试");
        }
    }

    /** post-create：上传 ID 已生成，先落一条 UPLOADING 记录。 */
    public void postCreate(TusdHookRequest request) {
        TusdHookRequest.Upload upload = requireUpload(request);
        if (upload.getId() == null) {
            return;
        }
        if (repository.findByUploadId(upload.getId()).isPresent()) {
            return; // tusd 重试导致的重复回调
        }
        try {
            repository.save(newEntity(upload, UploadFileEntity.UploadStatus.UPLOADING));
        } catch (DataIntegrityViolationException ex) {
            // 两次回调同时穿过上面的存在性检查时，由唯一约束兜底；重试方忽略即可
            log.debug("post-create 并发重复回调，已忽略 uploadId={}", upload.getId());
            return;
        }
        log.info("上传开始 uploadId={} file={} size={}", upload.getId(),
                safeMeta(upload).get("filename"), upload.getSize());
    }

    /** post-finish：服务端分片合并完成；带 sha256 时进入异步校验，通过后才置 COMPLETED。 */
    public void postFinish(TusdHookRequest request) {
        TusdHookRequest.Upload upload = requireUpload(request);
        if (upload.getId() == null) {
            return;
        }
        UploadFileEntity entity = repository.findByUploadId(upload.getId())
                .orElseGet(() -> newEntity(upload, UploadFileEntity.UploadStatus.UPLOADING));

        Map<String, String> storage = upload.getStorage();
        if (storage != null && storage.get("Key") != null) {
            entity.setStorageType(storage.get("Type"));
            entity.setBucket(storage.get("Bucket"));
            entity.setObjectKey(storage.get("Key"));
        }
        if (upload.getSize() != null) {
            entity.setSizeBytes(upload.getSize());
        } else if (upload.getOffset() != null) {
            entity.setSizeBytes(upload.getOffset());
        }
        entity.setOffsetBytes(upload.getOffset());
        if (upload.getSize() != null && upload.getOffset() != null
                && !upload.getSize().equals(upload.getOffset())) {
            log.warn("上传结束但 offset 与 size 不一致，可能存在截断 uploadId={} size={} offset={}",
                    entity.getUploadId(), upload.getSize(), upload.getOffset());
        }

        UploadFileEntity.UploadStatus previous = entity.getStatus();
        boolean hasObject = entity.getObjectKey() != null && !entity.getObjectKey().isBlank();
        boolean hasSha = entity.getSha256() != null && !entity.getSha256().isBlank();

        if (!hasSha || !hasObject) {
            // 旧版/未携带哈希的续传：没有可对比的声明，保持原有行为直接完成，但同样登记物理对象引用
            entity.setStatus(UploadFileEntity.UploadStatus.COMPLETED);
            entity.setFinishedAt(Instant.now());
            entity.setUpdatedAt(Instant.now());
            repository.save(entity);
            try {
                objectService.registerNew(entity.getBucket(), entity.getObjectKey(),
                        entity.getSizeBytes(), entity.getSha256());
            } catch (DataIntegrityViolationException ex) {
                log.debug("对象已登记，忽略重复 post-finish uploadId={}", upload.getId());
            }
            log.info("上传完成(无哈希校验) uploadId={} studentId={} size={} objectKey={}",
                    entity.getUploadId(), entity.getStudentId(), entity.getSizeBytes(), entity.getObjectKey());
            return;
        }

        if (previous == UploadFileEntity.UploadStatus.COMPLETED
                || previous == UploadFileEntity.UploadStatus.VERIFYING
                || previous == UploadFileEntity.UploadStatus.CORRUPT) {
            // tusd 重试导致的重复回调：不重复调度校验
            log.debug("忽略重复 post-finish uploadId={} status={}", upload.getId(), previous);
            return;
        }

        entity.setStatus(UploadFileEntity.UploadStatus.VERIFYING);
        entity.setFinishedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        repository.save(entity);

        log.info("上传结束，进入异步 SHA-256 校验 uploadId={} studentId={} size={} objectKey={}",
                entity.getUploadId(), entity.getStudentId(), entity.getSizeBytes(), entity.getObjectKey());
        verifyService.verifyAsync(entity.getUploadId(), entity.getBucket(), entity.getObjectKey(),
                entity.getSha256(), entity.getSizeBytes());
    }

    /** post-terminate：客户端取消上传，tusd 已清理分片。 */
    @Transactional
    public void postTerminate(TusdHookRequest request) {
        TusdHookRequest.Upload upload = requireUpload(request);
        if (upload.getId() == null) {
            return;
        }
        // 业务删除会主动调用 tusd DELETE，而 tusd 在返回 204 之后才异步回抛 post-terminate；
        // 若此处“先查再改”，会把刚写入的 DELETED 覆盖回 TERMINATED，
        // 导致已删除文件重新出现在列表里。改用条件更新，由 SQL 判断当前状态。
        int updated = repository.updateStatusUnless(upload.getId(),
                UploadFileEntity.UploadStatus.TERMINATED,
                UploadFileEntity.UploadStatus.DELETED,
                Instant.now());
        if (updated > 0) {
            log.info("上传已终止 uploadId={}", upload.getId());
        } else {
            log.debug("忽略 terminate 回调：记录已逻辑删除 uploadId={}", upload.getId());
        }
    }

    // ------------------------------------------------------------------ 内部

    /**
     * 解析并校验身份：元数据里的 studentId 必须与上传凭证一致。
     *
     * <p>凭证是无状态 HMAC，不带会话；两者缺一都拒绝。
     */
    private long resolveStudentId(Map<String, String> meta, TusdHookRequest request) {
        String rawStudentId = meta.get("studentId");
        if (rawStudentId == null || rawStudentId.isBlank()) {
            rawStudentId = request.header("X-Student-Id");
        }
        if (rawStudentId == null || rawStudentId.isBlank()) {
            throw new BizException(401, "缺少 studentId");
        }
        String token = meta.get("uploadToken");
        if (token == null || token.isBlank()) {
            token = request.header("X-Upload-Token");
        }
        long tokenStudentId = tokenService.verify(token);

        long studentId;
        try {
            studentId = Long.parseLong(rawStudentId.trim());
        } catch (NumberFormatException ex) {
            throw new BizException(401, "studentId 非法");
        }
        if (studentId != tokenStudentId) {
            throw new BizException(401, "上传凭证与 studentId 不匹配");
        }
        return studentId;
    }

    private void validateSize(TusdHookRequest.Upload upload) {
        if (upload.isSizeIsDeferred() || upload.getSize() == null) {
            throw new BizException(400, "必须提供文件大小（不支持延迟长度上传）");
        }
        if (upload.getSize() <= 0) {
            throw new BizException(400, "文件大小必须大于 0");
        }
        long max = properties.getSecurity().getMaxFileSize();
        if (upload.getSize() > max) {
            throw new BizException(413, "文件超过上限 " + ByteSize.format(max));
        }
    }

    private int normalizeStatus(int code) {
        return code >= 400 && code <= 599 ? code : 400;
    }

    private TusdHookRequest.Upload requireUpload(TusdHookRequest request) {
        if (request == null || request.getEvent() == null || request.getEvent().getUpload() == null) {
            throw new IllegalArgumentException("tusd hook 请求缺少 Upload");
        }
        return request.getEvent().getUpload();
    }

    private Map<String, String> safeMeta(TusdHookRequest.Upload upload) {
        return upload.getMetaData() == null ? Map.of() : upload.getMetaData();
    }

    private UploadFileEntity newEntity(TusdHookRequest.Upload upload, UploadFileEntity.UploadStatus status) {
        Map<String, String> meta = safeMeta(upload);
        Instant now = Instant.now();
        UploadFileEntity entity = new UploadFileEntity();
        entity.setUploadId(upload.getId());
        entity.setStudentId(parseLongOrNull(meta.get("studentId")));
        entity.setFileName(Optional.ofNullable(meta.get("filename")).orElse("unnamed"));
        entity.setContentType(meta.get("filetype"));
        entity.setSizeBytes(upload.getSize());
        entity.setOffsetBytes(upload.getOffset());
        entity.setStatus(status);
        entity.setMetaData(meta);
        entity.setSha256(readSha256(meta));
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        if (status == UploadFileEntity.UploadStatus.COMPLETED) {
            entity.setFinishedAt(now);
        }
        return entity;
    }

    /** 校验并归一化 tus 元数据里的 sha256：没传返回 null，格式不对直接拒绝创建。 */
    private String normalizeSha(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase();
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new BizException(400, "sha256 必须为 64 位十六进制");
        }
        return normalized;
    }

    /** 落库时读 sha256：pre-create 已校验，这里只做兜底清洗，非法值当作没传。 */
    private String readSha256(Map<String, String> meta) {
        String raw = meta == null ? null : meta.get("sha256");
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase();
        return normalized.matches("[0-9a-f]{64}") ? normalized : null;
    }

    private Long parseLongOrNull(String raw) {
        try {
            return raw == null ? null : Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}