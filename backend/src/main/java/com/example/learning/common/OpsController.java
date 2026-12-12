package com.example.learning.common;

import com.example.learning.config.PromptLoader;
import com.example.learning.dto.response.MqMetricsResponse;
import com.example.learning.dto.response.RateLimitMetricsResponse;
import com.example.learning.service.MqMetricsService;
import com.example.learning.service.RateLimitMetricsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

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

    @GetMapping("/health")
    public ApiResult<Map<String, String>> health() {
        return ApiResult.success(Map.of("status", "UP"));
    }

    /** 消息队列实时指标：供监控大屏轮询。 */
    @GetMapping("/mq/metrics")
    public ApiResult<MqMetricsResponse> mqMetrics() {
        return ApiResult.success(mqMetricsService.metrics());
    }

    /** 限流与令牌桶实时指标：供监控大屏轮询。 */
    @GetMapping("/rate-limit/metrics")
    public ApiResult<RateLimitMetricsResponse> rateLimitMetrics() {
        return ApiResult.success(rateLimitMetricsService.metrics());
    }

    @PostMapping("/prompts/reload")
    public ApiResult<Void> reloadPrompts() {
        promptLoader.invalidateAll();
        return ApiResult.success();
    }
}