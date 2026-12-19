package com.example.learning.repository;

import com.example.learning.entity.LearningEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface LearningEventRepository extends JpaRepository<LearningEventEntity, Long> {

    List<LearningEventEntity> findByStudentIdAndCreatedAtAfter(Long studentId, Instant after);

    @Query("select count(e) from LearningEventEntity e where e.createdAt >= :from and e.createdAt < :to")
    long countCreatedBetween(@Param("from") Instant from, @Param("to") Instant to);
}