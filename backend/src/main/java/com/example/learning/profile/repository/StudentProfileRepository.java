package com.example.learning.profile.repository;

import com.example.learning.profile.entity.StudentProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;



/**
 * 学生画像 JPA 仓库，AI Agent 抽取的能力档位、薄弱点、近期主题均落于此。
 */
public interface StudentProfileRepository extends JpaRepository<StudentProfileEntity, Long> {

    List<StudentProfileEntity> findByStudentIdOrderByVersionDesc(Long studentId);

    Optional<StudentProfileEntity> findTopByStudentIdOrderByVersionDesc(Long studentId);

    @Query("select count(distinct p.studentId) from StudentProfileEntity p")
    long countDistinctStudents();

    @Query("select sum(p.version) from StudentProfileEntity p")
    Long sumVersions();

    @Query("select avg(p.confidence) from StudentProfileEntity p")
    Double averageConfidence();
}
