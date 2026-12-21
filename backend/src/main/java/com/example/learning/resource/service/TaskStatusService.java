package com.example.learning.resource.service;

import com.example.learning.common.BizException;
import com.example.learning.telemetry.dto.response.MqMetricsResponse.TaskCounters;
import com.example.learning.resource.dto.response.TaskStatusResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;

/**
 * 任务状态存储（Redis Hash）。
 *
 * <p>为什么放 Redis 而不是数据库：状态是高频读写的临时数据，
 * 且多个后端实例共享，Redis 天然支持跨实例读取与 TTL 自动清理。
 */
@Service
@RequiredArgsConstructor
public class TaskStatusService {

    private static final String KEY_PREFIX = "task:status:";
    /** 累计计数，供监控大屏展示 */
    private static final String STAT_PREFIX = "task:stat:";
    private static final Duration TTL = Duration.ofHours(24);

    private final StringRedisTemplate stringRedisTemplate;

    public void markQueued(String taskId) {
        write(taskId, "QUEUED", "");
        increment("submitted");
    }

    public void markRunning(String taskId) {
        write(taskId, "RUNNING", "");
    }

    public void markDone(String taskId) {
        write(taskId, "DONE", "");
        increment("done");
    }

    public void markFailed(String taskId, String error) {
        write(taskId, "FAILED", error == null ? "" : error);
        increment("failed");
    }

    public TaskCounters counters() {
        return new TaskCounters(
                readCounter("submitted"),
                readCounter("done"),
                readCounter("failed"));
    }

    public TaskStatusResponse get(String taskId) {
        Map<Object, Object> values = stringRedisTemplate.opsForHash().entries(KEY_PREFIX + taskId);
        if (values.isEmpty()) {
            throw BizException.notFound("任务");
        }
        String status = String.valueOf(values.getOrDefault("status", "UNKNOWN"));
        long updatedAt = parseLong(values.get("updatedAt"));
        String error = String.valueOf(values.getOrDefault("error", ""));
        return new TaskStatusResponse(taskId, status, updatedAt, error);
    }

    private void write(String taskId, String status, String error) {
        String key = KEY_PREFIX + taskId;
        stringRedisTemplate.opsForHash().putAll(key, Map.of(
                "status", status,
                "updatedAt", String.valueOf(System.currentTimeMillis()),
                "error", error));
        stringRedisTemplate.expire(key, TTL);
    }

    private long parseLong(Object value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private void increment(String name) {
        stringRedisTemplate.opsForValue().increment(STAT_PREFIX + name);
    }

    private long readCounter(String name) {
        String value = stringRedisTemplate.opsForValue().get(STAT_PREFIX + name);
        return value == null ? 0L : parseLong(value);
    }
}
