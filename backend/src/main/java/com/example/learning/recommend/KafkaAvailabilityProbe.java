package com.example.learning.recommend;

import com.example.learning.config.LearningKafkaProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.AdminClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Kafka 可用性探测：推荐接口据此决定「是否降级提示」。
 *
 * <p>探测结果缓存 10 秒：大屏/推荐页刷新频率远高于 10 秒，
 * 每次都 describeCluster 会给 broker 平白增加连接压力。
 * 投递/消费的成功与失败也会直接写进来，探测只是兜底。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaAvailabilityProbe {

    private static final long CACHE_MS = 10_000;

    private final ObjectProvider<KafkaAdmin> kafkaAdminProvider;
    private final LearningKafkaProperties properties;

    private volatile boolean available = true;
    private volatile long lastCheckedAt = 0;
    private volatile String lastError;

    public boolean enabled() {
        return properties.isEnabled();
    }

    public boolean isAvailable() {
        if (!properties.isEnabled()) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - lastCheckedAt < CACHE_MS) {
            return available;
        }
        synchronized (this) {
            if (now - lastCheckedAt < CACHE_MS) {
                return available;
            }
            available = probe();
            lastCheckedAt = System.currentTimeMillis();
        }
        return available;
    }

    public void markSuccess() {
        available = true;
        lastCheckedAt = System.currentTimeMillis();
        lastError = null;
    }

    public void markFailure(Throwable error) {
        available = false;
        lastCheckedAt = System.currentTimeMillis();
        lastError = error == null ? "unknown" : error.getClass().getSimpleName() + ": " + error.getMessage();
    }

    public String lastError() {
        return lastError;
    }

    private boolean probe() {
        KafkaAdmin admin = kafkaAdminProvider.getIfAvailable();
        if (admin == null) {
            return false;
        }
        try (AdminClient client = AdminClient.create(admin.getConfigurationProperties())) {
            client.describeCluster().clusterId().get(1, TimeUnit.SECONDS);
            return true;
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            log.debug("Kafka 不可用: {}", lastError);
            return false;
        }
    }
}
