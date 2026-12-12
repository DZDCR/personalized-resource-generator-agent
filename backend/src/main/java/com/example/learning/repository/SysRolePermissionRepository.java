package com.example.learning.repository;

import com.example.learning.entity.SysRolePermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface SysRolePermissionRepository extends JpaRepository<SysRolePermissionEntity, Long> {

    List<SysRolePermissionEntity> findByRoleId(Long roleId);

    List<SysRolePermissionEntity> findByRoleIdIn(List<Long> roleIds);

    @Transactional
    void deleteByRoleId(Long roleId);
}
