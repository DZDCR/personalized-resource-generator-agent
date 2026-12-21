package com.example.learning.rbac.repository;

import com.example.learning.rbac.entity.SysUserRoleEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;



/**
 * 系统用户-角色关联表仓库。
 */
public interface SysUserRoleRepository extends JpaRepository<SysUserRoleEntity, Long> {

    List<SysUserRoleEntity> findByUserId(Long userId);

    List<SysUserRoleEntity> findByRoleId(Long roleId);

    @Transactional
    void deleteByUserId(Long userId);
}
