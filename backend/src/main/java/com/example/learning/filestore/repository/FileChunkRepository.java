package com.example.learning.filestore.repository;

import com.example.learning.filestore.entity.FileChunkEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;



/**
 * 文件分片 JPA 仓库，记录大文件 Multipart 上传进度。
 */
public interface FileChunkRepository extends JpaRepository<FileChunkEntity, Long> {

    List<FileChunkEntity> findByFileIdOrderByChunkIndexAsc(Long fileId);

    long countByFileId(Long fileId);

    boolean existsByFileIdAndChunkIndex(Long fileId, Integer chunkIndex);

    @Transactional
    void deleteByFileId(Long fileId);
}
