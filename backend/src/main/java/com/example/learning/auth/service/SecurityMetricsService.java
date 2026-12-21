package com.example.learning.auth.service;

import com.example.learning.auth.dto.AuthViews.AuditView;
import com.example.learning.auth.dto.AuthViews.PageView;
import com.example.learning.auth.entity.UserStatus;
import com.example.learning.auth.repository.AuthConstraintRepository;
import com.example.learning.auth.repository.AuthPermissionRepository;
import com.example.learning.auth.repository.AuthRoleRepository;
import com.example.learning.auth.repository.AuthUserRepository;
import com.example.learning.auth.dto.response.SecurityMetricsResponse;
import com.example.learning.auth.dto.response.SecurityMetricsResponse.RecentAudit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 安全运维大屏数据：账号状态、今日登录成功/失败、审计事件与最近安全记录。
 */
@Service
@RequiredArgsConstructor
public class SecurityMetricsService {

    private static final int RECENT_AUDIT_SIZE = 8;

    private final AuthUserRepository userRepository;
    private final AuthRoleRepository roleRepository;
    private final AuthPermissionRepository permissionRepository;
    private final AuthConstraintRepository constraintRepository;
    private final AuthAuditService auditService;

    @Transactional(readOnly = true)
    public SecurityMetricsResponse metrics() {
        Instant now = Instant.now();
        Instant today = AuthAuditService.startOfToday();

        PageView<AuditView> recent = auditService.search(
                null, null, null, null, null, 0, RECENT_AUDIT_SIZE);
        List<RecentAudit> recentAudit = recent.items().stream()
                .map(item -> new RecentAudit(
                        item.id() == null ? 0L : item.id(),
                        item.eventType(),
                        item.username(),
                        item.success(),
                        item.ip(),
                        item.detail(),
                        item.createdAt() == null ? 0L : item.createdAt().toEpochMilli()))
                .toList();

        return new SecurityMetricsResponse(
                now.toEpochMilli(),
                userRepository.count(),
                userRepository.countByStatus(UserStatus.ACTIVE),
                userRepository.countByStatus(UserStatus.DISABLED),
                userRepository.countByLockedUntilAfter(now),
                roleRepository.count(),
                permissionRepository.count(),
                constraintRepository.count(),
                auditService.countLogins(true, today),
                auditService.countLogins(false, today),
                auditService.countByEventType("LOGIN_LOCKED", today),
                auditService.countAll(today),
                auditService.countAll(null),
                recentAudit);
    }
}
