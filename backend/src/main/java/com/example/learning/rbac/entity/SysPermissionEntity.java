package com.example.learning.rbac.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * 权限表（对应禅道 zt_grouppriv 的 module + method 二元组，本系统提升为独立权限资源）。
 * 三级权限：MENU 菜单、API 接口、DATA 数据行级。
 */
@Data
@Entity
@Table(name = "sys_permission",
        uniqueConstraints = @UniqueConstraint(name = "uk_sys_permission_code", columnNames = "code"),
        indexes = @Index(name = "idx_sys_permission_parent", columnList = "parent_id"))
public class SysPermissionEntity {

    public enum Type {
        MENU, API, DATA
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 权限编码，如 resource:generate、path:read */
    @Column(nullable = false, length = 128)
    private String code;

    @Column(nullable = false, length = 64)
    private String name;

    /** 所属模块，如 resource、path、profile */
    @Column(length = 64)
    private String module;

    /** HTTP 方法或 DATA 标识，如 GET / POST / DATA */
    @Column(length = 16)
    private String method;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Type type;

    private Long parentId;

    private Integer sort;

    private Instant createdAt;
}
