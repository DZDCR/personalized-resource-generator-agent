package com.example.learning.telemetry.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * 任务与限流计数快照（一次采样一行）。
 *
 * <p>计数在 Redis 里是累计值，这里按采样时刻留一份快照：
 * 趋势图用 max(增量) 还原每分钟的完成/失败量，也能回答「失败是何时开始涨的」。
 */
@Data
@Entity
@Table(name = "mq_task_stat_sample")
public class MqTaskStatSampleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Instant sampledAt;

    @Column(nullable = false)
    private long submitted;

    @Column(nullable = false)
    private long done;

    @Column(nullable = false)
    private long failed;

    /** 限流放行次数 */
    @Column(nullable = false)
    private long allowed;

    /** 限流拒绝次数 */
    @Column(nullable = false)
    private long denied;

    /** 当前令牌桶剩余令牌（读时按流逝时间补算，不写回） */
    @Column(nullable = false)
    private double bucketTokens;

    /** 任务计数或限流数据采集失败时为 true */
    @Column(nullable = false)
    private boolean degraded;
}
