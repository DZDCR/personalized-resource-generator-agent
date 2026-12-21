package com.example.learning.assessment.repository;

import com.example.learning.assessment.entity.AssessmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;



/**
 * 学习评估 JPA 仓库，按学生取最近一次评估报告用于画像更新。
 */
public interface AssessmentRepository extends JpaRepository<AssessmentEntity, Long> {

    Optional<AssessmentEntity> findTopByStudentIdOrderByCreatedAtDesc(Long studentId);

    Optional<AssessmentEntity> findTopByOrderByCreatedAtDesc();
}
