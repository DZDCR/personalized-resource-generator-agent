package com.example.learning.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Kafka 拓扑：只有 learning.event 一个主题。
 *
 * <p>topic 由 KafkaAdmin 自动创建（本机 KRaft 单节点，副本数 1）。
 * 关掉 app.kafka.enabled 时不会注册 topic 与消费者，
 * 应用在没有 Kafka 的环境里也能完整启动。
 */
@Slf4j
@Configuration
@EnableKafka
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class KafkaConfig {

    private final LearningKafkaProperties properties;

    @Bean
    public NewTopic learningEventTopic() {
        log.info("声明 Kafka 主题 {} partitions={} replicas={}",
                properties.getLearningTopic(), properties.getPartitions(), properties.getReplicas());
        return TopicBuilder.name(properties.getLearningTopic())
                .partitions(properties.getPartitions())
                .replicas(properties.getReplicas())
                .build();
    }
}
