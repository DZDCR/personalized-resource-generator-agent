package com.example.learning.telemetry.repository;

import com.example.learning.telemetry.entity.MqTaskStatSampleEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;



/**
 * 任务统计样本 JPA 仓库，记录 AI 资源生成任务的耗时/成功率/排队时长。
 */
public interface MqTaskStatSampleRepository extends JpaRepository<MqTaskStatSampleEntity, Long> {

    /**
     * 计数快照按桶聚合。
     *
     * <p>计数是累计值，桶内取 max 表示「桶末尾的累计量」；
     * 前端拿相邻桶相减即可得到该时间段的新增完成/失败数。
     */
    @Query(value = """
            select floor(unix_timestamp(sampled_at) / :bucketSeconds) * :bucketSeconds as bucket_epoch,
                   max(submitted),
                   max(done),
                   max(failed),
                   max(allowed),
                   max(denied),
                   max(bucket_tokens),
                   max(degraded)
            from mq_task_stat_sample
            where sampled_at >= :fromTime
              and sampled_at <= :toTime
            group by bucket_epoch
            order by bucket_epoch
            """, nativeQuery = true)
    List<Object[]> downsample(@Param("fromTime") Instant fromTime,
                              @Param("toTime") Instant toTime,
                              @Param("bucketSeconds") int bucketSeconds);

    @Modifying
    @Transactional
    @Query("delete from MqTaskStatSampleEntity s where s.sampledAt < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
