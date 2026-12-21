package com.example.learning.rbac.repository;

import com.example.learning.rbac.entity.SysUserEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;



/**
 * 系统用户 JPA 仓库，支持按用户名/账号查询。
 */
public interface SysUserRepository extends JpaRepository<SysUserEntity, Long> {

    Optional<SysUserEntity> findByUsername(String username);

    List<SysUserEntity> findByDeptId(Long deptId);
}
