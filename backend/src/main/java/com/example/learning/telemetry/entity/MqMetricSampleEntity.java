package com.example.learning.telemetry.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * 队列指标采样（一次采样 × 一个队列一行）。
 *
 * <p>为什么要落库：Management API 只能给「此刻」，趋势曲线必须靠历史点；
 * 采样值同时被打上 degraded 标记，前端才能区分「真的没流量」和「没采到数据」。
 */
@Data
@Entity
@Table(name = "mq_metric_sample")
public class MqMetricSampleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Instant sampledAt;

    @Column(nullable = false, length = 128)
    private String queueName;

    /** 待消费消息数 */
    @Column(nullable = false)
    private long readyCount;

    /** 已投递未确认消息数（降级路径拿不到，记 0） */
    @Column(nullable = false)
    private long unackedCount;

    @Column(nullable = false)
    private int consumers;

    /** 入队速率（条/秒） */
    @Column(nullable = false)
    private double publishRate;

    /** 投递速率（条/秒） */
    @Column(nullable = false)
    private double deliverRate;

    /** 该行是否来自降级采集（Management API 不可用） */
    @Column(nullable = false)
    private boolean degraded;
}
