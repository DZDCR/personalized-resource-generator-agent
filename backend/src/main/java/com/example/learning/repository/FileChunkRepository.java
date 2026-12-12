package com.example.learning.repository;

import com.example.learning.entity.FileChunkEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface FileChunkRepository extends JpaRepository<FileChunkEntity, Long> {

    List<FileChunkEntity> findByFileIdOrderByChunkIndexAsc(Long fileId);

    long countByFileId(Long fileId);

    boolean existsByFileIdAndChunkIndex(Long fileId, Integer chunkIndex);

    @Transactional
    void deleteByFileId(Long fileId);
}
