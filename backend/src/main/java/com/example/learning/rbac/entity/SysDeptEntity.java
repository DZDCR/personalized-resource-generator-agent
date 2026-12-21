package com.example.learning.rbac.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * 部门表（对应禅道 zt_dept）。
 * 采用 parent_id + path 的树形结构，path 形如 ",1,4,"，便于查询子孙部门。
 */
@Data
@Entity
@Table(name = "sys_dept", indexes = @Index(name = "idx_sys_dept_parent", columnList = "parent_id"))
public class SysDeptEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 上级部门，null 表示根部门 */
    private Long parentId;

    @Column(nullable = false, length = 128)
    private String name;

    /** 层级路径，形如 ",1,4," */
    @Column(length = 255)
    private String path;

    private Integer sort;

    private Instant createdAt;
}
