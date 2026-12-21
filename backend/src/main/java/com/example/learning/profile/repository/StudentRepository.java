package com.example.learning.profile.repository;

import com.example.learning.profile.entity.StudentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;



/**
 * 学生档案 JPA 仓库，基础学生信息（年级/专业/绑定聊天身份）。
 */
public interface StudentRepository extends JpaRepository<StudentEntity, Long> {

    Optional<StudentEntity> findByStudentNo(String studentNo);
}