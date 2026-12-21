package com.example.learning.sys.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.sys.entity.SysMenu;
import com.example.learning.sys.service.MenuService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 动态菜单管理端接口：维护菜单名称、路径、权限码、排序和显隐。
 */
@RestController
@RequestMapping("/api/admin/menus")
@RequiredArgsConstructor
@PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
public class MenuAdminController {

    private final MenuService menuService;

    @GetMapping
    public ApiResult<List<SysMenu>> tree() {
        return ApiResult.success(menuService.listAdminTree());
    }

    @PostMapping
    public ApiResult<SysMenu> create(@RequestBody MenuRequest request) {
        return ApiResult.success(menuService.create(
                request.parentId(), request.name(), request.path(), request.component(),
                request.icon(), request.sortOrder(), request.permissionCode(),
                request.visible(), request.status()));
    }

    @PutMapping("/{id}")
    public ApiResult<SysMenu> update(@PathVariable Long id, @RequestBody MenuRequest request) {
        return ApiResult.success(menuService.update(
                id, request.parentId(), request.name(), request.path(), request.component(),
                request.icon(), request.sortOrder(), request.permissionCode(),
                request.visible(), request.status()));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        menuService.delete(id);
        return ApiResult.success(null);
    }

    public record MenuRequest(Long parentId, String name, String path, String component,
                              String icon, Integer sortOrder, String permissionCode,
                              Boolean visible, Boolean status) {
    }
}
