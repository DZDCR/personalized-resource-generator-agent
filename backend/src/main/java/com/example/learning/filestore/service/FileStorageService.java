package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.dto.request.ChunkInitRequest;
import com.example.learning.filestore.dto.response.ChunkInitResponse;
import com.example.learning.filestore.dto.response.ChunkStatusResponse;
import com.example.learning.filestore.dto.response.FileUploadResponse;
import com.example.learning.filestore.entity.FileChunkEntity;
import com.example.learning.filestore.entity.StoredFileEntity;
import com.example.learning.filestore.repository.FileChunkRepository;
import com.example.learning.filestore.repository.StoredFileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * 文件存储服务。
 * 小文件：一次请求批量写入并按批入库（saveAll）。
 * 大文件：初始化上传会话 → 分片上传（可续传）→ 后台异步重组 → SHA-256 校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileStorageService {

    /** 小文件批量接口的单文件上限，超过请走分片上传 */
    private static final long MAX_SMALL_FILE_BYTES = 16L * 1024 * 1024;

    private final StoredFileRepository fileRepository;
    private final FileChunkRepository chunkRepository;
    private final FileAssembler fileAssembler;
    private final FileStoragePaths paths;

    /** 小文件批量写入：一次请求上传多个文件，落盘后 saveAll 批量入库。 */
    @Transactional
    public List<FileUploadResponse> batchUpload(MultipartFile[] files, Long ownerId) {
        if (files == null || files.length == 0) {
            throw new BizException(400, "文件列表为空");
        }

        List<StoredFileEntity> entities = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            if (file.getSize() > MAX_SMALL_FILE_BYTES) {
                throw new BizException(400,
                        "文件超过小文件上限 16MB，请使用分片上传: " + file.getOriginalFilename());
            }
            entities.add(writeSmallFile(file, ownerId));
        }
        if (entities.isEmpty()) {
            throw new BizException(400, "没有可保存的文件");
        }

        List<StoredFileEntity> saved = fileRepository.saveAll(entities);
        log.info("batch uploaded {} small files", saved.size());
        return saved.stream().map(this::toResponse).toList();
    }

    /**
     * 初始化分片上传。
     * 命中已完成文件时返回 completed=true（秒传）；命中未完成会话时返回已上传分片（续传）。
     */
    @Transactional
    public ChunkInitResponse initChunkUpload(ChunkInitRequest request) {
        String sha = normalizeSha(request.getSha256());

        if (sha != null) {
            var completed = fileRepository.findFirstBySha256AndStatus(sha, StoredFileEntity.Status.COMPLETED);
            if (completed.isPresent()) {
                log.info("instant upload hit: sha={}", sha);
                return new ChunkInitResponse(completed.get().getFileKey(), true,
                        completed.get().getTotalChunks(), List.of());
            }
            var uploading = fileRepository.findFirstBySha256AndStatusOrderByIdDesc(
                    sha, StoredFileEntity.Status.UPLOADING);
            if (uploading.isPresent()) {
                StoredFileEntity file = uploading.get();
                log.info("resume upload: key={}, uploaded={}/{}", file.getFileKey(),
                        chunkRepository.countByFileId(file.getId()), file.getTotalChunks());
                return new ChunkInitResponse(file.getFileKey(), false, file.getTotalChunks(),
                        uploadedIndexes(file.getId()));
            }
        }

        String fileKey = UUID.randomUUID().toString();
        try {
            paths.createChunkDir(fileKey);
        } catch (IOException e) {
            throw new BizException(500, "创建分片目录失败: " + e.getMessage());
        }

        StoredFileEntity entity = new StoredFileEntity();
        entity.setFileKey(fileKey);
        entity.setOriginalName(FileStoragePaths.sanitize(request.getFileName()));
        entity.setSize(request.getFileSize());
        entity.setTotalChunks(request.getTotalChunks());
        entity.setSha256(sha);
        entity.setStatus(StoredFileEntity.Status.UPLOADING);
        entity.setOwnerId(request.getOwnerId());
        entity.setCreatedAt(Instant.now());
        fileRepository.save(entity);

        return new ChunkInitResponse(fileKey, false, request.getTotalChunks(), List.of());
    }

    /** 上传单个分片；重复上传同一下标按幂等处理。全部分片到齐后自动触发后台重组。 */
    @Transactional
    public ChunkStatusResponse uploadChunk(String fileKey, int chunkIndex, MultipartFile chunkFile) {
        StoredFileEntity file = require(fileKey);
        if (file.getStatus() == StoredFileEntity.Status.COMPLETED) {
            return buildStatus(file);
        }
        if (file.getStatus() != StoredFileEntity.Status.UPLOADING) {
            throw new BizException(409, "文件状态不允许继续上传: " + file.getStatus());
        }
        if (chunkIndex < 0 || chunkIndex >= file.getTotalChunks()) {
            throw new BizException(400, "分片下标越界: " + chunkIndex);
        }
        if (chunkFile == null || chunkFile.isEmpty()) {
            throw new BizException(400, "分片内容为空");
        }

        if (!chunkRepository.existsByFileIdAndChunkIndex(file.getId(), chunkIndex)) {
            Path dest = paths.chunkPath(fileKey, chunkIndex);
            try {
                paths.createChunkDir(fileKey);
                String sha = copyAndDigest(chunkFile.getInputStream(), dest);

                FileChunkEntity chunk = new FileChunkEntity();
                chunk.setFileId(file.getId());
                chunk.setChunkIndex(chunkIndex);
                chunk.setSize(chunkFile.getSize());
                chunk.setSha256(sha);
                chunk.setCreatedAt(Instant.now());
                chunkRepository.save(chunk);
            } catch (IOException e) {
                try {
                    Files.deleteIfExists(dest);
                } catch (IOException ignored) {
                    // 忽略残留分片清理异常
                }
                throw new BizException(500, "写入分片失败: " + e.getMessage());
            }
        }

        long uploaded = chunkRepository.countByFileId(file.getId());
        if (uploaded >= file.getTotalChunks()) {
            triggerAfterCommit(file.getId());
        }
        return buildStatus(file);
    }

    /** 手动触发后台重组（所有分片已到齐时）。 */
    @Transactional
    public ChunkStatusResponse merge(String fileKey) {
        StoredFileEntity file = require(fileKey);
        if (file.getStatus() == StoredFileEntity.Status.COMPLETED) {
            return buildStatus(file);
        }
        long uploaded = chunkRepository.countByFileId(file.getId());
        if (uploaded < file.getTotalChunks()) {
            throw new BizException(409, "分片未上传完整: " + uploaded + "/" + file.getTotalChunks());
        }
        triggerAfterCommit(file.getId());
        return buildStatus(file);
    }

    @Transactional(readOnly = true)
    public ChunkStatusResponse status(String fileKey) {
        return buildStatus(require(fileKey));
    }

    @Transactional(readOnly = true)
    public StoredFileEntity metadata(String fileKey) {
        return require(fileKey);
    }

    @Transactional(readOnly = true)
    public StoredFileEntity requireCompleted(String fileKey) {
        StoredFileEntity file = require(fileKey);
        if (file.getStatus() != StoredFileEntity.Status.COMPLETED || file.getStoragePath() == null) {
            throw new BizException(409, "文件尚未完成: " + file.getStatus());
        }
        return file;
    }

    public Path physicalPath(StoredFileEntity file) {
        return paths.resolveRelative(file.getStoragePath());
    }

    private StoredFileEntity writeSmallFile(MultipartFile file, Long ownerId) {
        String fileKey = UUID.randomUUID().toString();
        String name = FileStoragePaths.sanitize(file.getOriginalFilename());
        try {
            Path dest = paths.finalPath(fileKey, name);
            String sha = copyAndDigest(file.getInputStream(), dest);

            StoredFileEntity entity = new StoredFileEntity();
            entity.setFileKey(fileKey);
            entity.setOriginalName(name);
            entity.setContentType(file.getContentType());
            entity.setSize(Files.size(dest));
            entity.setSha256(sha);
            entity.setTotalChunks(1);
            entity.setStatus(StoredFileEntity.Status.COMPLETED);
            entity.setStoragePath(paths.relative(dest));
            entity.setOwnerId(ownerId);
            entity.setCreatedAt(Instant.now());
            entity.setCompletedAt(Instant.now());
            return entity;
        } catch (IOException e) {
            throw new BizException(500, "写入文件失败: " + name + " - " + e.getMessage());
        }
    }

    private ChunkStatusResponse buildStatus(StoredFileEntity file) {
        List<FileChunkEntity> chunks = chunkRepository.findByFileIdOrderByChunkIndexAsc(file.getId());
        List<Integer> uploaded = chunks.stream().map(FileChunkEntity::getChunkIndex).toList();
        Set<Integer> uploadedSet = new HashSet<>(uploaded);
        List<Integer> missing = IntStream.range(0, file.getTotalChunks())
                .filter(i -> !uploadedSet.contains(i))
                .boxed()
                .toList();
        return new ChunkStatusResponse(file.getFileKey(), file.getStatus().name(),
                file.getTotalChunks(), uploaded.size(), uploaded, missing, file.getSize(), file.getSha256());
    }

    private List<Integer> uploadedIndexes(Long fileId) {
        return chunkRepository.findByFileIdOrderByChunkIndexAsc(fileId).stream()
                .map(FileChunkEntity::getChunkIndex)
                .toList();
    }

    private StoredFileEntity require(String fileKey) {
        return fileRepository.findByFileKey(fileKey)
                .orElseThrow(() -> BizException.notFound("文件"));
    }

    private void triggerAfterCommit(Long fileId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    fileAssembler.assembleAsync(fileId);
                }
            });
        } else {
            fileAssembler.assembleAsync(fileId);
        }
    }

    private String copyAndDigest(InputStream in, Path dest) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
        try (DigestInputStream din = new DigestInputStream(in, digest);
             OutputStream out = Files.newOutputStream(dest, StandardOpenOption.CREATE_NEW)) {
            din.transferTo(out);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private String normalizeSha(String sha) {
        if (sha == null || sha.isBlank()) {
            return null;
        }
        String normalized = sha.trim().toLowerCase();
        if (normalized.length() != 64) {
            throw new BizException(400, "sha256 长度必须为 64 位十六进制");
        }
        return normalized;
    }

    private FileUploadResponse toResponse(StoredFileEntity entity) {
        return new FileUploadResponse(entity.getId(), entity.getFileKey(), entity.getOriginalName(),
                entity.getSize(), entity.getSha256(), entity.getStatus().name(), entity.getStoragePath());
    }
}
