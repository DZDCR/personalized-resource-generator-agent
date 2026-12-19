package com.example.learning.repository;

import com.example.learning.entity.StudentProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface StudentProfileRepository extends JpaRepository<StudentProfileEntity, Long> {

    List<StudentProfileEntity> findByStudentIdOrderByVersionDesc(Long studentId);

    Optional<StudentProfileEntity> findTopByStudentIdOrderByVersionDesc(Long studentId);

    @Query("select count(distinct p.studentId) from StudentProfileEntity p")
    long countDistinctStudents();

    @Query("select sum(p.version) from StudentProfileEntity p")
    Long sumVersions();

    @Query("select avg(p.confidence) from StudentProfileEntity p where p.confidence is not null")
    Double averageConfidence();
}