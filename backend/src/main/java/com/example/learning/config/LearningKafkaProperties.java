package com.example.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Kafka 相关配置（对应 application.yml 的 app.kafka）。
 *
 * <p>Kafka 在本系统里只有一个职责：承载学习行为事件流。
 * 任务队列、重试、死信仍然是 RabbitMQ —— 两者不混用，
 * 否则「任务可靠投递」和「行为流高吞吐」会互相拖累。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.kafka")
public class LearningKafkaProperties {

    /** 关闭后不建 topic、不起消费者，事件投递直接跳过（用于没有 Kafka 的环境） */
    private boolean enabled = true;

    /** 学习行为事件主题 */
    private String learningTopic = "learning.event";

    /** 分区数：按 studentId 取模分区，保证同一学生的行为有序 */
    private int partitions = 3;

    private short replicas = 1;
}
