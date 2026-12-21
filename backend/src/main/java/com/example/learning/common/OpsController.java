package com.example.learning.common;

import com.example.learning.auth.service.SecurityMetricsService;
import com.example.learning.config.PromptLoader;
import com.example.learning.telemetry.dto.response.MqMetricHistoryResponse;
import com.example.learning.telemetry.dto.response.MqMetricsResponse;
import com.example.learning.telemetry.dto.response.RateLimitMetricsResponse;
import com.example.learning.auth.dto.response.SecurityMetricsResponse;
import com.example.learning.telemetry.service.LearningMetricsService;
import com.example.learning.telemetry.service.MqMetricHistoryService;
import com.example.learning.telemetry.service.MqMetricSampler;
import com.example.learning.telemetry.service.MqMetricsService;
import com.example.learning.telemetry.service.MqMetricsStreamService;
import com.example.learning.telemetry.service.RateLimitMetricsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运维接口：健康检查、Prompt 热更新（可选）、监控指标。
 */
@RestController
@RequestMapping("/api/ops")
@RequiredArgsConstructor
public class OpsController {

    private final PromptLoader promptLoader;
    private final MqMetricsService mqMetricsService;
    private final RateLimitMetricsService rateLimitMetricsService;
    private final MqMetricSampler mqMetricSampler;
    private final MqMetricHistoryService mqMetricHistoryService;
    private final MqMetricsStreamService mqMetricsStreamService;
    private final LearningMetricsService learningMetricsService;
    private final SecurityMetricsService securityMetricsService;

    @GetMapping("/health")
    public ApiResult<Map<String, String>> health() {
        return ApiResult.success(Map.of("status", "UP"));
    }

    /** 消息队列实时指标：当前状态卡片用，不落库、不缓存。 */
    @GetMapping("/mq/metrics")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public ApiResult<MqMetricsResponse> mqMetrics() {
        return ApiResult.success(mqMetricsService.metrics());
    }

    /** 限流与令牌桶实时指标。 */
    @GetMapping("/rate-limit/metrics")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public ApiResult<RateLimitMetricsResponse> rateLimitMetrics() {
        return ApiResult.success(rateLimitMetricsService.metrics());
    }

    /**
     * 队列指标历史（按时间桶下采样），趋势曲线唯一数据源。
     *
     * @param minutes       回看多少分钟
     * @param bucketSeconds 桶宽（秒）；服务端会夹逼到 [5, 3600]
     */
    @GetMapping("/mq/metrics/history")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public ApiResult<MqMetricHistoryResponse> mqMetricsHistory(
            @RequestParam(defaultValue = "30") int minutes,
            @RequestParam(defaultValue = "30") int bucketSeconds) {
        return ApiResult.success(mqMetricHistoryService.history(minutes, bucketSeconds));
    }

    /**
     * 采样结果实时推送（SSE）：事件名 metrics，载荷为 MqMetricsSnapshot。
     * 大屏靠它刷新，不再发起 HTTP 轮询。
     */
    @GetMapping(value = "/mq/metrics/stream", produces = "text/event-stream;charset=UTF-8")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public SseEmitter mqMetricsStream() {
        return mqMetricsStreamService.register();
    }

    /** 学习指标：活跃学生、资源完成率、测验正确率、推荐点击率。 */
    @GetMapping("/learning/metrics")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public ApiResult<Map<String, Object>> learningMetrics() {
        return ApiResult.success(learningMetricsService.metrics());
    }

    /** 采样器自身状态：大屏据此提示「采样已关闭/间隔多少」。 */
    @GetMapping("/mq/metrics/sampler")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public ApiResult<Map<String, Object>> samplerStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("enabled", mqMetricSampler.enabled());
        status.put("intervalMs", mqMetricSampler.intervalMs());
        status.put("retentionHours", mqMetricSampler.retentionHours());
        status.put("subscribers", mqMetricsStreamService.subscriberCount());
        return ApiResult.success(status);
    }

    /** 认证安全态势：账号状态、今日登录与最近审计事件，供后端安全大屏使用。 */
    @GetMapping("/security/metrics")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public ApiResult<SecurityMetricsResponse> securityMetrics() {
        return ApiResult.success(securityMetricsService.metrics());
    }

    @PostMapping("/prompts/reload")
    @PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
    public ApiResult<Void> reloadPrompts() {
        promptLoader.invalidateAll();
        return ApiResult.success();
    }
}
