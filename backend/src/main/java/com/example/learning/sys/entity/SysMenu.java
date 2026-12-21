package com.example.learning.sys.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 动态菜单实体。菜单树由数据库维护，前端按当前用户权限动态渲染。
 */
@Data
@TableName("sys_menu")
public class SysMenu {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long parentId;

    private String name;

    private String path;

    /** 前端组件标识，预留给动态路由使用 */
    private String component;

    private String icon;

    private Integer sortOrder;

    /** 访问该菜单所需的权限码；为空表示登录即可见 */
    private String permissionCode;

    private Boolean visible;

    private Boolean status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableField(exist = false)
    private List<SysMenu> children = new ArrayList<>();
}
