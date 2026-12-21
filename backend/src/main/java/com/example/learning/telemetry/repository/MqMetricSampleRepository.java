package com.example.learning.telemetry.repository;

import com.example.learning.telemetry.entity.MqMetricSampleEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;



/**
 * 消息队列指标样本 JPA 仓库，持久化生产者/消费者吞吐、积压量采样数据。
 */
public interface MqMetricSampleRepository extends JpaRepository<MqMetricSampleEntity, Long> {

    /**
     * 按时间桶下采样。
     *
     * <p>趋势曲线只关心「每个桶的平均水位」，逐点返回会把几百个采样点全推给浏览器。
     * 分桶在 SQL 里做（floor(unix_timestamp / 桶宽)），避免把原始行拉到应用侧再聚合。
     */
    @Query(value = """
            select floor(unix_timestamp(sampled_at) / :bucketSeconds) * :bucketSeconds as bucket_epoch,
                   avg(ready_count),
                   avg(unacked_count),
                   avg(consumers),
                   avg(publish_rate),
                   avg(deliver_rate),
                   max(degraded)
            from mq_metric_sample
            where queue_name = :queueName
              and sampled_at >= :fromTime
              and sampled_at <= :toTime
            group by bucket_epoch
            order by bucket_epoch
            """, nativeQuery = true)
    List<Object[]> downsampleByQueue(@Param("queueName") String queueName,
                                     @Param("fromTime") Instant fromTime,
                                     @Param("toTime") Instant toTime,
                                     @Param("bucketSeconds") int bucketSeconds);

    @Modifying
    @Transactional
    @Query("delete from MqMetricSampleEntity s where s.sampledAt < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
