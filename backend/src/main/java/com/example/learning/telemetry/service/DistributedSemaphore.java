package com.example.learning.telemetry.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * 基于 Redis ZSET + Lua 的分布式信号量：限制"同一时刻最多 N 个任务"。
 *
 * <p>用途：大模型调用属于稀缺资源，即便队列里堆了很多任务，
 * 也最多只有 maxPermits 个任务真正同时调用 LLM，避免把第三方配额打爆。
 *
 * <p>用 ZSET 而不是简单计数器：score 存租约到期时间，
 * 持有者进程崩溃没来得及 release 时，过期票据会被下次抢占自动清理，不会永久死锁。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DistributedSemaphore {

    private final StringRedisTemplate stringRedisTemplate;
    private final DefaultRedisScript<Long> semaphoreAcquireScript;

    /**
     * 尝试抢占一个并发名额。
     *
     * @return 成功返回票据 ID（释放时使用），失败返回 null
     */
    public String tryAcquire(String name, int maxPermits, Duration lease) {
        String permitId = UUID.randomUUID().toString();
        Long allowed = stringRedisTemplate.execute(
                semaphoreAcquireScript,
                List.of(key(name)),
                String.valueOf(maxPermits),
                permitId,
                String.valueOf(System.currentTimeMillis()),
                String.valueOf(lease.toMillis()));

        return Long.valueOf(1L).equals(allowed) ? permitId : null;
    }

    /** 释放名额（ZREM 单命令本身是原子的）。 */
    public void release(String name, String permitId) {
        if (permitId == null) {
            return;
        }
        stringRedisTemplate.opsForZSet().remove(key(name), permitId);
    }

    private String key(String name) {
        return "sem:" + name;
    }
}
