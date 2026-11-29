package com.example.learning.repository;

import com.example.learning.entity.SysDeptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SysDeptRepository extends JpaRepository<SysDeptEntity, Long> {

    List<SysDeptEntity> findByParentIdOrderBySortAsc(Long parentId);
}
