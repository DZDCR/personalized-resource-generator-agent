package com.example.learning.tutor.repository;

import com.example.learning.tutor.entity.TutorSessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;



/**
 * AI 辅导会话 JPA 仓库，按学生倒序取历史辅导对话。
 */
public interface TutorSessionRepository extends JpaRepository<TutorSessionEntity, Long> {

    List<TutorSessionEntity> findByStudentIdOrderByIdDesc(Long studentId);
}
