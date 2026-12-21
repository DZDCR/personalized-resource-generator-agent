package com.example.learning.rbac.repository;

import com.example.learning.rbac.entity.SysPermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import com.example.learning.rbac.entity.SysUserRoleEntity;
import com.example.learning.rbac.entity.SysRolePermissionEntity;



/**
 * 系统权限 JPA 仓库，按角色/部门聚合查询权限点。
 */
public interface SysPermissionRepository extends JpaRepository<SysPermissionEntity, Long> {

    Optional<SysPermissionEntity> findByCode(String code);

    List<SysPermissionEntity> findByModuleOrderBySortAsc(String module);

    /**
     * 按用户查询其全部权限编码：用户 -> 角色 -> 权限。
     */
    @Query("""
            select p.code from SysPermissionEntity p
            where p.id in (
                select rp.permissionId from SysRolePermissionEntity rp
                where rp.roleId in (
                    select ur.roleId from SysUserRoleEntity ur
                    where ur.userId = :userId
                )
            )
            order by p.code
            """)
    List<String> findCodesByUserId(@Param("userId") Long userId);
}
