package com.example.learning.repository;

import com.example.learning.entity.ResourceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ResourceRepository extends JpaRepository<ResourceEntity, Long> {

    List<ResourceEntity> findByStudentIdAndType(Long studentId, ResourceEntity.ResourceType type);

    List<ResourceEntity> findByTopicContaining(String topic);

    List<ResourceEntity> findByTaskId(String taskId);

    Optional<ResourceEntity> findFirstByTaskIdAndType(String taskId, ResourceEntity.ResourceType type);

    long countByType(ResourceEntity.ResourceType type);

    long countByStatus(String status);

    List<ResourceEntity> findTop6ByOrderByCreatedAtDesc();

    @Query("select count(r) from ResourceEntity r where r.createdAt >= :from and r.createdAt < :to")
    long countCreatedBetween(@Param("from") Instant from, @Param("to") Instant to);
}