package com.example.learning.rbac.repository;

import com.example.learning.rbac.entity.SysRoleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;



/**
 * 系统角色 JPA 仓库，支持按角色编码唯一查询。
 */
public interface SysRoleRepository extends JpaRepository<SysRoleEntity, Long> {

    Optional<SysRoleEntity> findByCode(String code);
}
