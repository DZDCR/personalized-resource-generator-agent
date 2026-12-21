package com.example.learning.recommend.repository;

import com.example.learning.recommend.entity.RecommendationResultEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;



/**
 * 推荐结果快照 JPA 仓库，记录每次推荐的打分明细，用于回答为什么推了这条。
 */
public interface RecommendationResultRepository extends JpaRepository<RecommendationResultEntity, Long> {

    List<RecommendationResultEntity> findTop50ByStudentIdOrderByCreatedAtDescScoreDesc(Long studentId);

    @Modifying
    @Transactional
    @Query("delete from RecommendationResultEntity r where r.studentId = :studentId and r.createdAt < :before")
    int deleteOlderThan(@Param("studentId") Long studentId, @Param("before") Instant before);
}
