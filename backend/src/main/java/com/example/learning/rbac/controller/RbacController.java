package com.example.learning.rbac.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.rbac.entity.SysPermissionEntity;
import com.example.learning.rbac.entity.SysRoleEntity;
import com.example.learning.rbac.service.RbacService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * RBAC 权限管理接口：角色、权限、用户授权与权限校验。
 */
@RestController
@RequestMapping("/api/rbac")
@RequiredArgsConstructor
public class RbacController {

    private final RbacService rbacService;

    @GetMapping("/roles")
    public ApiResult<List<SysRoleEntity>> roles() {
        return ApiResult.success(rbacService.allRoles());
    }

    @PostMapping("/roles")
    public ApiResult<SysRoleEntity> createRole(@RequestBody SysRoleEntity role) {
        return ApiResult.success(rbacService.createRole(role));
    }

    @PostMapping("/roles/{roleId}/permissions")
    public ApiResult<Void> bindPermissions(@PathVariable Long roleId,
                                           @RequestBody List<Long> permissionIds) {
        rbacService.bindPermissions(roleId, permissionIds);
        return ApiResult.success();
    }

    @GetMapping("/permissions")
    public ApiResult<List<SysPermissionEntity>> permissions() {
        return ApiResult.success(rbacService.allPermissions());
    }

    @PostMapping("/permissions")
    public ApiResult<SysPermissionEntity> createPermission(@RequestBody SysPermissionEntity permission) {
        return ApiResult.success(rbacService.createPermission(permission));
    }

    @GetMapping("/users/{userId}/roles")
    public ApiResult<List<SysRoleEntity>> userRoles(@PathVariable Long userId) {
        return ApiResult.success(rbacService.rolesOf(userId));
    }

    @PostMapping("/users/{userId}/roles")
    public ApiResult<Void> assignRoles(@PathVariable Long userId, @RequestBody List<Long> roleIds) {
        rbacService.assignRoles(userId, roleIds);
        return ApiResult.success();
    }

    @GetMapping("/users/{userId}/permissions")
    public ApiResult<List<String>> userPermissions(@PathVariable Long userId) {
        return ApiResult.success(rbacService.permissionCodesOf(userId));
    }

    @GetMapping("/users/{userId}/permissions/{code}/check")
    public ApiResult<Boolean> checkPermission(@PathVariable Long userId, @PathVariable String code) {
        return ApiResult.success(rbacService.hasPermission(userId, code));
    }
}
