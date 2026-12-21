package com.example.learning.auth.dto.response;

import java.util.List;

/**
 * 后端安全运维大屏指标：账号安全、登录审计与最近安全事件。
 */
public record SecurityMetricsResponse(
        long generatedAt,
        long users,
        long activeUsers,
        long disabledUsers,
        long lockedUsers,
        long roles,
        long permissions,
        long constraints,
        long loginSuccessToday,
        long loginFailureToday,
        long loginLockedToday,
        long auditEventsToday,
        long auditEventsTotal,
        List<RecentAudit> recentAudit
) {

    public record RecentAudit(
            long id,
            String eventType,
            String username,
            boolean success,
            String ip,
            String detail,
            long createdAt
    ) {
    }
}
