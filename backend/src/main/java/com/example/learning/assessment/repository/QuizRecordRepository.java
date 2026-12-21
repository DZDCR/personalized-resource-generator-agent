package com.example.learning.assessment.repository;

import com.example.learning.assessment.entity.QuizRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;



/**
 * 测验记录 JPA 仓库，按学生/时间范围聚合题目完成情况。
 */
public interface QuizRecordRepository extends JpaRepository<QuizRecordEntity, Long> {

    List<QuizRecordEntity> findByStudentIdOrderByCreatedAtDesc(Long studentId);

    List<QuizRecordEntity> findTop10ByStudentIdOrderByCreatedAtDesc(Long studentId);

    @Query("select avg(q.score) from QuizRecordEntity q")
    Double averageScore();
}
