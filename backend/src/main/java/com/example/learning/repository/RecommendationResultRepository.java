package com.example.learning.repository;

import com.example.learning.entity.RecommendationResultEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

public interface RecommendationResultRepository extends JpaRepository<RecommendationResultEntity, Long> {

    List<RecommendationResultEntity> findTop50ByStudentIdOrderByCreatedAtDescScoreDesc(Long studentId);

    @Modifying
    @Transactional
    @Query("delete from RecommendationResultEntity r where r.studentId = :studentId and r.createdAt < :before")
    int deleteOlderThan(@Param("studentId") Long studentId, @Param("before") Instant before);
}
