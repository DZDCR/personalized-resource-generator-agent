package com.example.learning.rbac.repository;

import com.example.learning.rbac.entity.SysRolePermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;



/**
 * 系统角色-权限关联表仓库。
 */
public interface SysRolePermissionRepository extends JpaRepository<SysRolePermissionEntity, Long> {

    List<SysRolePermissionEntity> findByRoleId(Long roleId);

    List<SysRolePermissionEntity> findByRoleIdIn(List<Long> roleIds);

    @Transactional
    void deleteByRoleId(Long roleId);
}
