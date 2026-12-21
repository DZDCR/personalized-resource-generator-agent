package com.example.learning.recommend.repository;

import com.example.learning.recommend.entity.LearningEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;



/**
 * 学习事件历史 JPA 仓库，作为 InterestWindowService 的冷启动兜底数据源。
 */
public interface LearningEventRepository extends JpaRepository<LearningEventEntity, Long> {

    List<LearningEventEntity> findByStudentIdAndCreatedAtAfter(Long studentId, Instant after);

    long countByCreatedAtBetween(Instant from, Instant to);
}
