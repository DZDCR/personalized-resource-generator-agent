package com.example.learning.filestore.repository;

import com.example.learning.filestore.entity.StoredFileEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;



/**
 * 已存储文件元数据 JPA 仓库，关联资源与具体文件对象。
 */
public interface StoredFileRepository extends JpaRepository<StoredFileEntity, Long> {

    Optional<StoredFileEntity> findByFileKey(String fileKey);

    /** 秒传：已完成的同 SHA-256 文件 */
    Optional<StoredFileEntity> findFirstBySha256AndStatus(String sha256, StoredFileEntity.Status status);

    /** 续传：同一 SHA-256 最近一次的未完成上传会话 */
    Optional<StoredFileEntity> findFirstBySha256AndStatusOrderByIdDesc(String sha256, StoredFileEntity.Status status);
}
