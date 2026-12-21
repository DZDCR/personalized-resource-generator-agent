package com.example.learning.rbac.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * 系统用户表（对应禅道 zt_user）。
 * 与业务表 students 通过 student_id 关联，实现登录账号与学员档案分离。
 */
@Data
@Entity
@Table(name = "sys_user",
        uniqueConstraints = @UniqueConstraint(name = "uk_sys_user_username", columnNames = "username"),
        indexes = @Index(name = "idx_sys_user_dept", columnList = "dept_id"))
public class SysUserEntity {

    public enum Status {
        ENABLED, DISABLED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String username;

    /** BCrypt 等算法加密后的密码，不存明文 */
    @Column(nullable = false, length = 128)
    private String passwordHash;

    @Column(length = 64)
    private String realName;

    @Column(length = 128)
    private String email;

    @Column(length = 32)
    private String phone;

    private Long deptId;

    /** 关联业务学员档案，非学员账号可为空 */
    private Long studentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    private Instant createdAt;

    private Instant updatedAt;
}
