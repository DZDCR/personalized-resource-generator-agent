package com.example.learning.repository;

import com.example.learning.entity.QuizRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface QuizRecordRepository extends JpaRepository<QuizRecordEntity, Long> {

    List<QuizRecordEntity> findByStudentIdOrderByCreatedAtDesc(Long studentId);

    List<QuizRecordEntity> findTop10ByStudentIdOrderByCreatedAtDesc(Long studentId);

    @Query("select avg(q.score) from QuizRecordEntity q where q.score is not null")
    Double averageScore();
}