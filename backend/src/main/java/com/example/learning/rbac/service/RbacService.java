package com.example.learning.rbac.service;

import com.example.learning.common.BizException;
import com.example.learning.rbac.entity.SysPermissionEntity;
import com.example.learning.rbac.entity.SysRoleEntity;
import com.example.learning.rbac.entity.SysRolePermissionEntity;
import com.example.learning.rbac.entity.SysUserRoleEntity;
import com.example.learning.rbac.repository.SysPermissionRepository;
import com.example.learning.rbac.repository.SysRolePermissionRepository;
import com.example.learning.rbac.repository.SysRoleRepository;
import com.example.learning.rbac.repository.SysUserRepository;
import com.example.learning.rbac.repository.SysUserRoleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * RBAC 权限服务。
 * 权限模型：用户 -< 用户角色 >- 角色 -< 角色权限 >- 权限，并支持部门数据范围。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RbacService {

    private final SysUserRepository userRepository;
    private final SysRoleRepository roleRepository;
    private final SysPermissionRepository permissionRepository;
    private final SysUserRoleRepository userRoleRepository;
    private final SysRolePermissionRepository rolePermissionRepository;

    /** 查询用户拥有的权限编码集合（用户 → 角色 → 权限）。 */
    @Transactional(readOnly = true)
    public List<String> permissionCodesOf(Long userId) {
        requireUser(userId);
        return permissionRepository.findCodesByUserId(userId);
    }

    /** 判断用户是否具备某权限。 */
    @Transactional(readOnly = true)
    public boolean hasPermission(Long userId, String code) {
        return permissionCodesOf(userId).contains(code);
    }

    @Transactional(readOnly = true)
    public List<SysRoleEntity> rolesOf(Long userId) {
        requireUser(userId);
        List<Long> roleIds = userRoleRepository.findByUserId(userId).stream()
                .map(SysUserRoleEntity::getRoleId)
                .toList();
        return roleRepository.findAllById(roleIds);
    }

    @Transactional(readOnly = true)
    public List<SysRoleEntity> allRoles() {
        return roleRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<SysPermissionEntity> allPermissions() {
        return permissionRepository.findAll();
    }

    @Transactional
    public SysRoleEntity createRole(SysRoleEntity role) {
        role.setId(null);
        if (role.getCode() == null || role.getCode().isBlank()) {
            throw new BizException(400, "角色编码不能为空");
        }
        if (roleRepository.findByCode(role.getCode()).isPresent()) {
            throw new BizException(409, "角色编码已存在: " + role.getCode());
        }
        if (role.getDataScope() == null) {
            role.setDataScope(SysRoleEntity.DataScope.SELF);
        }
        role.setCreatedAt(Instant.now());
        return roleRepository.save(role);
    }

    @Transactional
    public SysPermissionEntity createPermission(SysPermissionEntity permission) {
        permission.setId(null);
        if (permission.getCode() == null || permission.getCode().isBlank()) {
            throw new BizException(400, "权限编码不能为空");
        }
        if (permissionRepository.findByCode(permission.getCode()).isPresent()) {
            throw new BizException(409, "权限编码已存在: " + permission.getCode());
        }
        if (permission.getType() == null) {
            permission.setType(SysPermissionEntity.Type.API);
        }
        permission.setCreatedAt(Instant.now());
        return permissionRepository.save(permission);
    }

    /** 重置角色权限：先删除旧绑定，再写入新绑定。 */
    @Transactional
    public void bindPermissions(Long roleId, List<Long> permissionIds) {
        if (!roleRepository.existsById(roleId)) {
            throw BizException.notFound("角色");
        }
        rolePermissionRepository.deleteByRoleId(roleId);
        rolePermissionRepository.flush();
        if (permissionIds == null || permissionIds.isEmpty()) {
            return;
        }
        List<Long> distinct = new LinkedHashSet<>(permissionIds).stream().toList();
        List<SysRolePermissionEntity> bindings = distinct.stream().map(pid -> {
            if (!permissionRepository.existsById(pid)) {
                throw BizException.notFound("权限 id=" + pid);
            }
            SysRolePermissionEntity entity = new SysRolePermissionEntity();
            entity.setRoleId(roleId);
            entity.setPermissionId(pid);
            return entity;
        }).toList();
        rolePermissionRepository.saveAll(bindings);
    }

    /** 重置用户角色。 */
    @Transactional
    public void assignRoles(Long userId, List<Long> roleIds) {
        requireUser(userId);
        userRoleRepository.deleteByUserId(userId);
        userRoleRepository.flush();
        if (roleIds == null || roleIds.isEmpty()) {
            return;
        }
        List<Long> distinct = new LinkedHashSet<>(roleIds).stream().toList();
        List<SysUserRoleEntity> bindings = distinct.stream().map(rid -> {
            if (!roleRepository.existsById(rid)) {
                throw BizException.notFound("角色 id=" + rid);
            }
            SysUserRoleEntity entity = new SysUserRoleEntity();
            entity.setUserId(userId);
            entity.setRoleId(rid);
            return entity;
        }).toList();
        userRoleRepository.saveAll(bindings);
    }

    private void requireUser(Long userId) {
        if (!userRepository.existsById(userId)) {
            throw BizException.notFound("用户");
        }
    }
}
