package com.example.learning.rbac.entity;

import jakarta.persistence.*;
import lombok.Data;

/**
 * 用户-角色关联表（对应禅道 zt_usergroup）。
 * 联合唯一约束保证同一用户不会重复绑定同一角色。
 */
@Data
@Entity
@Table(name = "sys_user_role",
        uniqueConstraints = @UniqueConstraint(name = "uk_sys_user_role", columnNames = {"user_id", "role_id"}),
        indexes = {
                @Index(name = "idx_sys_user_role_user", columnList = "user_id"),
                @Index(name = "idx_sys_user_role_role", columnList = "role_id")
        })
public class SysUserRoleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "role_id", nullable = false)
    private Long roleId;
}
