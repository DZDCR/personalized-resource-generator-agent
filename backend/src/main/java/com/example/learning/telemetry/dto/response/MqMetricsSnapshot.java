package com.example.learning.telemetry.dto.response;

import com.example.learning.telemetry.dto.response.MqMetricsResponse.QueueStats;
import com.example.learning.telemetry.dto.response.MqMetricsResponse.TaskCounters;

/**
 * 采样结果（SSE 实时推送载荷）。
 *
 * <p>与 {@link MqMetricsResponse} 的区别：多了限流快照和 persisted 标志。
 * persisted=false 表示这次采样没能写进数据库 —— 前端要据此提示
 * 「看到了实时值，但趋势曲线不会新增点」，而不是假装数据已经入库。
 */
public record MqMetricsSnapshot(
        long timestamp,
        boolean managementAvailable,
        QueueStats main,
        QueueStats retry,
        QueueStats deadLetter,
        TaskCounters counters,
        RateLimitMetricsResponse rateLimit,
        boolean persisted
) {
}
