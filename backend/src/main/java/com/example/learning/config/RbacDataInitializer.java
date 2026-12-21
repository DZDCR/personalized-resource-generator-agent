package com.example.learning.config;

import com.example.learning.rbac.entity.SysPermissionEntity;
import com.example.learning.rbac.entity.SysRoleEntity;
import com.example.learning.rbac.entity.SysRolePermissionEntity;
import com.example.learning.rbac.repository.SysPermissionRepository;
import com.example.learning.rbac.repository.SysRolePermissionRepository;
import com.example.learning.rbac.repository.SysRoleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * RBAC 初始化：首次启动时写入内置角色与权限，方便课程演示与接口联调。
 * 已存在角色时不做任何修改，避免覆盖线上配置。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RbacDataInitializer implements ApplicationRunner {

    private final SysRoleRepository roleRepository;
    private final SysPermissionRepository permissionRepository;
    private final SysRolePermissionRepository rolePermissionRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (roleRepository.count() > 0) {
            return;
        }

        List<SysPermissionEntity> permissions = List.of(
                permission("profile:read", "查看学习画像", "profile", "GET"),
                permission("profile:write", "更新学习画像", "profile", "POST"),
                permission("resource:read", "查看学习资源", "resource", "GET"),
                permission("resource:generate", "生成学习资源", "resource", "POST"),
                permission("path:read", "查看学习路径", "path", "GET"),
                permission("path:generate", "生成学习路径", "path", "POST"),
                permission("assessment:read", "查看评估报告", "assessment", "GET"),
                permission("quiz:submit", "提交测试", "quiz", "POST"),
                permission("tutor:chat", "AI 辅导问答", "tutor", "POST"),
                permission("file:upload", "上传文件", "file", "POST"),
                permission("file:download", "下载文件", "file", "GET"),
                permission("rbac:manage", "权限管理", "rbac", "POST")
        );
        permissionRepository.saveAll(permissions);
        Map<String, Long> permissionIds = permissions.stream()
                .collect(Collectors.toMap(SysPermissionEntity::getCode, SysPermissionEntity::getId));

        SysRoleEntity admin = role("ADMIN", "管理员", "拥有全部权限", SysRoleEntity.DataScope.ALL);
        SysRoleEntity teacher = role("TEACHER", "教师", "查看本部门学习数据", SysRoleEntity.DataScope.DEPT);
        SysRoleEntity student = role("STUDENT", "学生", "仅访问本人数据", SysRoleEntity.DataScope.SELF);
        roleRepository.saveAll(List.of(admin, teacher, student));

        bind(admin.getId(), permissionIds.values().stream().toList());
        bind(teacher.getId(), codes(permissionIds,
                "profile:read", "resource:read", "path:read",
                "assessment:read", "file:upload", "file:download"));
        bind(student.getId(), codes(permissionIds,
                "profile:read", "resource:read", "path:read", "quiz:submit",
                "tutor:chat", "file:upload", "file:download"));

        log.info("RBAC seed data initialized: roles=3, permissions={}", permissions.size());
    }

    private SysPermissionEntity permission(String code, String name, String module, String method) {
        SysPermissionEntity entity = new SysPermissionEntity();
        entity.setCode(code);
        entity.setName(name);
        entity.setModule(module);
        entity.setMethod(method);
        entity.setType(SysPermissionEntity.Type.API);
        entity.setCreatedAt(Instant.now());
        return entity;
    }

    private SysRoleEntity role(String code, String name, String description, SysRoleEntity.DataScope scope) {
        SysRoleEntity entity = new SysRoleEntity();
        entity.setCode(code);
        entity.setName(name);
        entity.setDescription(description);
        entity.setDataScope(scope);
        entity.setCreatedAt(Instant.now());
        return entity;
    }

    private List<Long> codes(Map<String, Long> ids, String... codes) {
        return java.util.Arrays.stream(codes).map(ids::get).toList();
    }

    private void bind(Long roleId, List<Long> permissionIds) {
        List<SysRolePermissionEntity> bindings = permissionIds.stream().map(pid -> {
            SysRolePermissionEntity entity = new SysRolePermissionEntity();
            entity.setRoleId(roleId);
            entity.setPermissionId(pid);
            return entity;
        }).toList();
        rolePermissionRepository.saveAll(bindings);
    }
}
