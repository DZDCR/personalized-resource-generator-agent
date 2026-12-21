package com.example.learning.telemetry.service;

import com.example.learning.config.MqMetricsSamplingProperties;
import com.example.learning.config.RabbitMqConfig;
import com.example.learning.telemetry.dto.response.MqMetricsResponse;
import com.example.learning.telemetry.dto.response.MqMetricsSnapshot;
import com.example.learning.telemetry.dto.response.RateLimitMetricsResponse;
import com.example.learning.telemetry.entity.MqMetricSampleEntity;
import com.example.learning.telemetry.entity.MqTaskStatSampleEntity;
import com.example.learning.telemetry.repository.MqMetricSampleRepository;
import com.example.learning.telemetry.repository.MqTaskStatSampleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 队列指标定时采样：采集 → 落库 → 实时推送。
 *
 * <p>三段职责刻意分开，任何一段失败都不能影响另外两段：
 * <ul>
 *   <li>采集失败（RabbitMQ 全挂）：本次跳过，保留上一次数据，不写 0 行；</li>
 *   <li>落库失败（MySQL 抖动）：persisted=false 推给前端，实时卡片仍然有值；</li>
 *   <li>推送失败：只影响 SSE 订阅者，入库不受影响。</li>
 * </ul>
 * 否则会出现「数据库里一片 0，看着像队列没流量」这种最误导人的情况。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MqMetricSampler {

    private static final long PRUNE_INTERVAL_MS = Duration.ofHours(1).toMillis();

    private final MqMetricsService mqMetricsService;
    private final RateLimitMetricsService rateLimitMetricsService;
    private final MqMetricSampleRepository sampleRepository;
    private final MqTaskStatSampleRepository statRepository;
    private final MqMetricsStreamService streamService;
    private final MqMetricsSamplingProperties properties;

    private final AtomicLong lastPruneAt = new AtomicLong(0);

    @Scheduled(fixedDelayString = "${app.mq.metrics.sample-interval-ms:5000}",
            initialDelayString = "${app.mq.metrics.initial-delay-ms:8000}")
    public void sample() {
        if (!properties.isSampleEnabled()) {
            return;
        }

        MqMetricsResponse metrics;
        try {
            metrics = mqMetricsService.metrics();
        } catch (Exception e) {
            log.warn("队列指标采集失败，本次不落库: {}", e.getMessage());
            return;
        }

        RateLimitMetricsResponse rateLimit = null;
        try {
            rateLimit = rateLimitMetricsService.metrics();
        } catch (Exception e) {
            // 限流是附属信息：拿不到就标记 degraded，不能因此丢掉队列指标
            log.debug("限流指标采集失败: {}", e.getMessage());
        }

        Instant sampledAt = Instant.now();
        boolean persisted = persist(metrics, rateLimit, sampledAt);
        pruneIfDue(sampledAt);
        streamService.broadcast("metrics", snapshot(metrics, rateLimit, sampledAt, persisted));
    }

    private boolean persist(MqMetricsResponse metrics, RateLimitMetricsResponse rateLimit, Instant sampledAt) {
        try {
            List<MqMetricSampleEntity> rows = new ArrayList<>(3);
            rows.add(queueRow(RabbitMqConfig.TASK_QUEUE, metrics.main(), sampledAt));
            rows.add(queueRow(RabbitMqConfig.RETRY_QUEUE, metrics.retry(), sampledAt));
            rows.add(queueRow(RabbitMqConfig.DLQ, metrics.deadLetter(), sampledAt));
            sampleRepository.saveAll(rows);

            MqTaskStatSampleEntity stat = new MqTaskStatSampleEntity();
            stat.setSampledAt(sampledAt);
            stat.setSubmitted(metrics.counters().submitted());
            stat.setDone(metrics.counters().done());
            stat.setFailed(metrics.counters().failed());
            stat.setAllowed(rateLimit == null ? 0 : rateLimit.stats().allowed());
            stat.setDenied(rateLimit == null ? 0 : rateLimit.stats().denied());
            stat.setBucketTokens(rateLimit == null ? 0 : rateLimit.bucket().tokens());
            stat.setDegraded(!metrics.managementAvailable() || rateLimit == null);
            statRepository.save(stat);
            return true;
        } catch (Exception e) {
            log.warn("队列指标落库失败（实时数据仍会推送）: {}", e.getMessage());
            return false;
        }
    }

    private MqMetricSampleEntity queueRow(String queueName,
                                          MqMetricsResponse.QueueStats stats,
                                          Instant sampledAt) {
        MqMetricSampleEntity row = new MqMetricSampleEntity();
        row.setSampledAt(sampledAt);
        row.setQueueName(queueName);
        row.setReadyCount(stats.ready());
        row.setUnackedCount(stats.unacked());
        row.setConsumers((int) stats.consumers());
        row.setPublishRate(stats.publishRate());
        row.setDeliverRate(stats.deliverRate());
        row.setDegraded(!stats.available());
        return row;
    }

    private MqMetricsSnapshot snapshot(MqMetricsResponse metrics,
                                       RateLimitMetricsResponse rateLimit,
                                       Instant sampledAt,
                                       boolean persisted) {
        return new MqMetricsSnapshot(
                sampledAt.toEpochMilli(),
                metrics.managementAvailable(),
                metrics.main(),
                metrics.retry(),
                metrics.deadLetter(),
                metrics.counters(),
                rateLimit,
                persisted);
    }

    /** 采样表是纯运维数据，过期就删；每小时顺带清理一次，不额外起任务。 */
    private void pruneIfDue(Instant now) {
        long previous = lastPruneAt.get();
        long current = now.toEpochMilli();
        if (current - previous < PRUNE_INTERVAL_MS || !lastPruneAt.compareAndSet(previous, current)) {
            return;
        }
        Instant before = now.minus(Duration.ofHours(Math.max(1, properties.getRetentionHours())));
        try {
            int samples = sampleRepository.deleteOlderThan(before);
            int stats = statRepository.deleteOlderThan(before);
            if (samples > 0 || stats > 0) {
                log.info("已清理过期采样数据：队列行 {} 条，计数行 {} 条（保留 {} 小时）",
                        samples, stats, properties.getRetentionHours());
            }
        } catch (Exception e) {
            log.warn("清理过期采样数据失败: {}", e.getMessage());
        }
    }

    /** 供运维接口展示采集是否在跑。 */
    public boolean enabled() {
        return properties.isSampleEnabled();
    }

    public long intervalMs() {
        return properties.getSampleIntervalMs();
    }

    public int retentionHours() {
        return properties.getRetentionHours();
    }
}
