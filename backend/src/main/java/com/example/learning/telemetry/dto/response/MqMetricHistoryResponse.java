package com.example.learning.telemetry.dto.response;

import java.util.List;

/**
 * 队列指标历史（按时间桶下采样），供大屏画趋势曲线。
 *
 * @param fromEpochMillis 查询区间起点
 * @param toEpochMillis   查询区间终点
 * @param bucketSeconds   每个桶的宽度（秒）
 * @param queues          队列维度的趋势点（三个队列混在一起，前端按 queue 分组）
 * @param stats           任务/限流计数快照的趋势点
 * @param hasData         区间内是否真的采到了数据：false 时前端必须提示「无历史数据」而不是画一条 0 线
 */
public record MqMetricHistoryResponse(
        long fromEpochMillis,
        long toEpochMillis,
        int bucketSeconds,
        List<QueuePoint> queues,
        List<StatPoint> stats,
        boolean hasData
) {

    /**
     * 一个桶内的队列平均值。
     *
     * @param degraded 桶内是否出现过降级采集：只要有一条降级就标记，避免把降级数据当真实速率
     */
    public record QueuePoint(
            long timestamp,
            String queue,
            long ready,
            long unacked,
            long consumers,
            double publishRate,
            double deliverRate,
            boolean degraded
    ) {
    }

    /** 一个桶末尾的累计计数快照。 */
    public record StatPoint(
            long timestamp,
            long submitted,
            long done,
            long failed,
            long allowed,
            long denied,
            double bucketTokens,
            boolean degraded
    ) {
    }
}
