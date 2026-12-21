package com.example.learning.telemetry.service;

import com.example.learning.config.RabbitMqConfig;
import com.example.learning.telemetry.dto.response.MqMetricHistoryResponse;
import com.example.learning.telemetry.dto.response.MqMetricHistoryResponse.QueuePoint;
import com.example.learning.telemetry.dto.response.MqMetricHistoryResponse.StatPoint;
import com.example.learning.telemetry.repository.MqMetricSampleRepository;
import com.example.learning.telemetry.repository.MqTaskStatSampleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 队列指标历史查询：按时间范围 + 桶宽下采样。
 *
 * <p>桶宽由调用方给（前端按「看多久」换算），服务端只负责夹逼到合理区间：
 * 桶宽小于采样间隔没有意义（一桶一个点），桶宽大于区间长度只会给出一个点。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MqMetricHistoryService {

    private static final int MIN_BUCKET_SECONDS = 5;
    private static final int MAX_BUCKET_SECONDS = 3600;
    private static final int MAX_MINUTES = 60 * 24 * 7;

    private final MqMetricSampleRepository sampleRepository;
    private final MqTaskStatSampleRepository statRepository;

    public MqMetricHistoryResponse history(int minutes, int bucketSeconds) {
        int safeMinutes = Math.max(1, Math.min(minutes, MAX_MINUTES));
        int bucket = Math.max(MIN_BUCKET_SECONDS, Math.min(bucketSeconds, MAX_BUCKET_SECONDS));

        Instant to = Instant.now();
        Instant from = to.minus(Duration.ofMinutes(safeMinutes));

        List<QueuePoint> queues = new ArrayList<>();
        for (String queue : List.of(RabbitMqConfig.TASK_QUEUE, RabbitMqConfig.RETRY_QUEUE, RabbitMqConfig.DLQ)) {
            queues.addAll(queuePoints(queue, from, to, bucket));
        }
        List<StatPoint> stats = statPoints(from, to, bucket);

        boolean hasData = !queues.isEmpty() || !stats.isEmpty();
        return new MqMetricHistoryResponse(from.toEpochMilli(), to.toEpochMilli(), bucket, queues, stats, hasData);
    }

    private List<QueuePoint> queuePoints(String queue, Instant from, Instant to, int bucket) {
        List<Object[]> rows = sampleRepository.downsampleByQueue(queue, from, to, bucket);
        List<QueuePoint> points = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            points.add(new QueuePoint(
                    epochMillis(row[0]),
                    queue,
                    Math.round(number(row[1])),
                    Math.round(number(row[2])),
                    (int) Math.round(number(row[3])),
                    round2(number(row[4])),
                    round2(number(row[5])),
                    bool(row[6])));
        }
        return points;
    }

    private List<StatPoint> statPoints(Instant from, Instant to, int bucket) {
        List<Object[]> rows = statRepository.downsample(from, to, bucket);
        List<StatPoint> points = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            points.add(new StatPoint(
                    epochMillis(row[0]),
                    Math.round(number(row[1])),
                    Math.round(number(row[2])),
                    Math.round(number(row[3])),
                    Math.round(number(row[4])),
                    Math.round(number(row[5])),
                    round2(number(row[6])),
                    bool(row[7])));
        }
        return points;
    }

    /**
     * 桶起点是 SQL 里的 unix 秒（DECIMAL），这里统一换成毫秒给前端。
     * MySQL 聚合函数的返回类型不稳定（Decimal / Double / Long 都可能），一律走 Number 转换。
     */
    private long epochMillis(Object value) {
        return Math.round(number(value) * 1000);
    }

    private double number(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0;
    }

    private boolean bool(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Number n) {
            return n.intValue() != 0;
        }
        return false;
    }

    private double round2(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
