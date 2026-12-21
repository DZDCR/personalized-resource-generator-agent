package com.example.learning.telemetry.service;

import com.example.learning.auth.service.SecurityMetricsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 把安全运维指标并入队列大屏的同一条 SSE 通道。
 *
 * <p>事件名 {@code security}，与队列采样事件 {@code metrics} 并列；
 * 没有大屏订阅者时不查询数据库。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SecurityMetricsBroadcaster {

    private final SecurityMetricsService securityMetricsService;
    private final MqMetricsStreamService streamService;

    @Scheduled(fixedDelayString = "${app.dashboard.security-refresh-ms:10000}",
            initialDelayString = "${app.dashboard.security-initial-delay-ms:3000}")
    public void push() {
        if (streamService.subscriberCount() == 0) {
            return;
        }
        try {
            streamService.broadcast("security", securityMetricsService.metrics());
        } catch (Exception e) {
            log.warn("安全运维指标采集失败，本轮跳过: {}", e.getMessage());
        }
    }
}
