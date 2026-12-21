package com.example.learning.telemetry.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 学习指标定时采集与推送：与 MQ 采样共用同一条 SSE 通道（事件名 learning），
 * 不新增中间件、不新增轮询接口。指标本身来自已落库的行为数据。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LearningMetricsSampler {

    private final LearningMetricsService learningMetricsService;
    private final MqMetricsStreamService streamService;

    @Scheduled(fixedDelayString = "${app.learning.metrics.sample-interval-ms:10000}",
            initialDelayString = "${app.learning.metrics.initial-delay-ms:6000}")
    public void sample() {
        if (streamService.subscriberCount() == 0) {
            // 没有订阅者就不查库，避免大屏关闭时空跑聚合查询
            return;
        }
        try {
            Map<String, Object> metrics = learningMetricsService.metrics();
            streamService.broadcast("learning", metrics);
        } catch (Exception e) {
            log.debug("学习指标采集失败（不影响 MQ 面板）: {}", e.getMessage());
        }
    }
}
