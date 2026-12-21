package com.example.learning.rbac.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * 角色表（对应禅道 zt_group，禅道用“分组”承载角色语义）。
 */
@Data
@Entity
@Table(name = "sys_role",
        uniqueConstraints = @UniqueConstraint(name = "uk_sys_role_code", columnNames = "code"))
public class SysRoleEntity {

    /** 数据范围：全部 / 本部门 / 仅本人 */
    public enum DataScope {
        ALL, DEPT, SELF
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String code;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(length = 255)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private DataScope dataScope;

    private Instant createdAt;
}
