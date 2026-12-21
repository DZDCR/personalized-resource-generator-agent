package com.example.learning.rbac.repository;

import com.example.learning.rbac.entity.SysDeptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;



/**
 * 系统部门 JPA 仓库，支持按部门名称模糊查询与层级结构遍历。
 */
public interface SysDeptRepository extends JpaRepository<SysDeptEntity, Long> {

    List<SysDeptEntity> findByParentIdOrderBySortAsc(Long parentId);
}
