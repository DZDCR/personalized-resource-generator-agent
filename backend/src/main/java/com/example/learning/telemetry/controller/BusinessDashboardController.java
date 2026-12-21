package com.example.learning.telemetry.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse;
import com.example.learning.telemetry.service.BusinessDashboardService;
import com.example.learning.telemetry.service.BusinessDashboardStreamService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 业务数据大屏接口（管理员专属）。
 *
 * <p>放在 /api/admin 下，并由 {@code system:ops} 权限点兜底：
 * 学生等普通账号既看不到菜单，也拿不到接口数据。</p>
 */
@RestController
@RequestMapping("/api/admin/dashboard")
@RequiredArgsConstructor
public class BusinessDashboardController {

    private final BusinessDashboardService businessDashboardService;
    private final BusinessDashboardStreamService businessDashboardStreamService;

    @GetMapping("/business")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public ApiResult<BusinessDashboardResponse> business() {
        return ApiResult.success(businessDashboardService.snapshot());
    }

    /** 业务大屏实时推送：后端按固定间隔采集业务表，事件名 business。 */
    @GetMapping(value = "/business/stream", produces = "text/event-stream;charset=UTF-8")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public SseEmitter businessStream() {
        return businessDashboardStreamService.register();
    }
}
