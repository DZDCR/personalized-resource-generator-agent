package com.example.learning.telemetry.dto.response;

/**
 * 消息队列监控指标（供大屏轮询）。
 */
public record MqMetricsResponse(
        long timestamp,
        boolean managementAvailable,
        QueueStats main,
        QueueStats retry,
        QueueStats deadLetter,
        TaskCounters counters
) {

    /**
     * 单个队列的实时指标。
     *
     * @param ready         待消费消息数
     * @param unacked       已投递但未确认的消息数
     * @param consumers     在线消费者数
     * @param publishRate   入队速率（条/秒）
     * @param deliverRate   投递速率（条/秒）
     * @param available     数据是否可用
     */
    public record QueueStats(
            String name,
            long ready,
            long unacked,
            long consumers,
            double publishRate,
            double deliverRate,
            boolean available
    ) {
    }

    /** 任务累计计数（Redis 计数）。 */
    public record TaskCounters(long submitted, long done, long failed) {
    }
}
