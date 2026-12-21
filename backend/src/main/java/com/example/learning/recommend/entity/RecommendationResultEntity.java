package com.example.learning.recommend.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * Kafka 学习事件算出的推荐结果。
 *
 * <p>Redis 的 rec:user:{id} 才是读路径；这张表用于事后排查
 * 「某个学生为什么被推了这条资源」：事件类型、得分、理由都在这里。
 */
@Data
@Entity
@Table(name = "recommendation_result")
public class RecommendationResultEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long studentId;

    @Column(nullable = false)
    private Long resourceId;

    @Column(length = 128)
    private String topic;

    @Column(length = 32)
    private String resourceType;

    @Column(length = 16)
    private String difficulty;

    @Column(nullable = false)
    private double score;

    @Column(length = 512)
    private String reason;

    /** 触发重算的事件类型，便于对照学习事件流 */
    @Column(length = 64)
    private String triggerEvent;

    @Column(nullable = false)
    private Instant createdAt;
}
