package com.example.learning.repository;

import com.example.learning.entity.TutorSessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TutorSessionRepository extends JpaRepository<TutorSessionEntity, Long> {

    List<TutorSessionEntity> findByStudentIdOrderByIdDesc(Long studentId);
}
