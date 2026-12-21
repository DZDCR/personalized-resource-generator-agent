package com.example.learning.path.repository;

import com.example.learning.path.entity.LearningPathEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;



/**
 * 学习路径 JPA 仓库，按学生取当前生效路径。
 */
public interface LearningPathRepository extends JpaRepository<LearningPathEntity, Long> {

    Optional<LearningPathEntity> findTopByStudentIdAndStatusOrderByUpdatedAtDesc(
            Long studentId, String status);
}