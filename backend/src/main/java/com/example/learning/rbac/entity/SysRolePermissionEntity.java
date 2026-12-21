package com.example.learning.rbac.entity;

import jakarta.persistence.*;
import lombok.Data;

/**
 * 角色-权限关联表（对应禅道 zt_grouppriv）。
 */
@Data
@Entity
@Table(name = "sys_role_permission",
        uniqueConstraints = @UniqueConstraint(name = "uk_sys_role_permission", columnNames = {"role_id", "permission_id"}),
        indexes = {
                @Index(name = "idx_sys_role_perm_role", columnList = "role_id"),
                @Index(name = "idx_sys_role_perm_perm", columnList = "permission_id")
        })
public class SysRolePermissionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "role_id", nullable = false)
    private Long roleId;

    @Column(name = "permission_id", nullable = false)
    private Long permissionId;
}
