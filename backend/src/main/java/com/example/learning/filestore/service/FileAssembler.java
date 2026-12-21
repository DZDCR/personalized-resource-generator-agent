package com.example.learning.filestore.service;

import com.example.learning.filestore.entity.FileChunkEntity;
import com.example.learning.filestore.entity.StoredFileEntity;
import com.example.learning.filestore.repository.FileChunkRepository;
import com.example.learning.filestore.repository.StoredFileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.BufferedOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

/**
 * 后台分片重组器：所有分片到齐后异步按序拼接、校验 SHA-256、落盘并清理分片目录。
 * 使用虚拟线程执行器，避免阻塞上传请求。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileAssembler {

    private final StoredFileRepository fileRepository;
    private final FileChunkRepository chunkRepository;
    private final FileStoragePaths paths;

    @Async("fileMergeExecutor")
    public void assembleAsync(Long fileId) {
        StoredFileEntity file = fileRepository.findById(fileId).orElse(null);
        if (file == null) {
            log.warn("merge skipped: file id={} not found", fileId);
            return;
        }
        if (file.getStatus() == StoredFileEntity.Status.COMPLETED) {
            return;
        }

        file.setStatus(StoredFileEntity.Status.MERGING);
        fileRepository.save(file);

        Path temp = null;
        try {
            List<FileChunkEntity> chunks = chunkRepository.findByFileIdOrderByChunkIndexAsc(fileId);
            if (chunks.size() != file.getTotalChunks()) {
                throw new IllegalStateException("分片数量不一致: " + chunks.size() + "/" + file.getTotalChunks());
            }

            Path dir = paths.finalDir();
            temp = dir.resolve(file.getFileKey() + ".part");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            try (OutputStream raw = Files.newOutputStream(temp,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                 DigestOutputStream out = new DigestOutputStream(new BufferedOutputStream(raw), digest)) {
                for (int i = 0; i < chunks.size(); i++) {
                    FileChunkEntity chunk = chunks.get(i);
                    if (chunk.getChunkIndex() != i) {
                        throw new IllegalStateException("分片下标缺失: 期望 " + i + "，实际 " + chunk.getChunkIndex());
                    }
                    Path chunkPath = paths.chunkPath(file.getFileKey(), i);
                    if (!Files.exists(chunkPath)) {
                        throw new IllegalStateException("分片文件缺失: " + chunkPath);
                    }
                    Files.copy(chunkPath, out);
                }
            }

            String actualSha = HexFormat.of().formatHex(digest.digest());
            if (file.getSha256() != null && !file.getSha256().isBlank()
                    && !file.getSha256().equalsIgnoreCase(actualSha)) {
                throw new IllegalStateException("SHA-256 校验失败");
            }

            Path target = paths.finalPath(file.getFileKey(), file.getOriginalName());
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            temp = null;

            file.setStoragePath(paths.relative(target));
            file.setSha256(actualSha);
            file.setSize(Files.size(target));
            file.setStatus(StoredFileEntity.Status.COMPLETED);
            file.setCompletedAt(Instant.now());
            fileRepository.save(file);
            chunkRepository.deleteByFileId(fileId);
            paths.deleteChunkDir(file.getFileKey());

            log.info("file assembled: key={}, size={}, chunks={}", file.getFileKey(), file.getSize(), chunks.size());
        } catch (Exception ex) {
            log.error("file assemble failed: key={}", file.getFileKey(), ex);
            file.setStatus(StoredFileEntity.Status.FAILED);
            fileRepository.save(file);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (Exception ignored) {
                    // 忽略临时文件清理异常
                }
            }
        }
    }
}
