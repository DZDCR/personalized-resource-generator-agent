package com.example.learning.resource.repository;

import com.example.learning.resource.entity.ResourceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;



/**
 * 学习资源 JPA 仓库，资源生成完成后入库，支持按主题/类型/难度多维度筛选。
 */
public interface ResourceRepository extends JpaRepository<ResourceEntity, Long> {

    List<ResourceEntity> findByStudentIdAndType(Long studentId, ResourceEntity.ResourceType type);

    List<ResourceEntity> findByTopicContaining(String topic);

    List<ResourceEntity> findByTaskId(String taskId);

    Optional<ResourceEntity> findFirstByTaskIdAndType(String taskId, ResourceEntity.ResourceType type);

    long countByType(ResourceEntity.ResourceType type);

    long countByStatus(String status);

    long countByCreatedAtBetween(Instant from, Instant to);

    List<ResourceEntity> findTop6ByOrderByCreatedAtDesc();
}
