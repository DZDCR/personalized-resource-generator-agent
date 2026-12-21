package com.example.learning.recommend;

import com.example.learning.common.JsonUtils;
import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.resource.repository.ResourceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * 学习行为事件消费：更新兴趣窗口 + 重算推荐。
 *
 * <p>异常一律就地吞掉并记日志：一条脏消息不该把消费位点卡死，
 * 更不该让「用户打开了描述怪异的资源」把整条推荐链路拖停。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class LearningEventConsumer {

    private final JsonUtils jsonUtils;
    private final ResourceRepository resourceRepository;
    private final InterestWindowService interestWindowService;
    private final RecommendationService recommendationService;
    private final KafkaAvailabilityProbe kafkaProbe;

    @KafkaListener(
            topics = "${app.kafka.learning-topic:learning.event}",
            groupId = "${spring.kafka.consumer.group-id:learning-recommendation}")
    public void onLearningEvent(ConsumerRecord<String, String> record) {
        try {
            LearningEvent event = jsonUtils.read(record.value(), LearningEvent.class);
            if (event == null || event.studentId() == null) {
                log.warn("学习事件缺少 studentId，已跳过 partition={} offset={}", record.partition(), record.offset());
                return;
            }
            kafkaProbe.markSuccess();
            LearningEvent enriched = enrich(event);
            interestWindowService.apply(enriched);
            recommendationService.recompute(enriched.studentId(), "kafka:" + enriched.eventType());
            log.info("学习事件已处理 student={} type={} topic={} partition={} offset={}",
                    enriched.studentId(), enriched.eventType(), enriched.topic(), record.partition(), record.offset());
        } catch (Exception e) {
            log.warn("学习事件处理失败（已跳过） partition={} offset={}: {}",
                    record.partition(), record.offset(), e.getMessage());
        }
    }

    /**
     * 用资源表里的真实标签补齐事件。
     * 只有资源 id、没有问题原文/主题的事件（练习提交、视频播放）靠这里补；
     * 答疑问题没有 id，就按「问题里是否出现已有主题名」匹配 —— 都是真实数据，不做模拟。
     */
    private LearningEvent enrich(LearningEvent event) {
        if (event.resourceId() != null) {
            Optional<ResourceEntity> resource = resourceRepository.findById(event.resourceId());
            if (resource.isPresent()) {
                ResourceEntity entity = resource.get();
                return event.enriched(entity.getTopic(), entity.getDifficulty(),
                        entity.getType() == null ? null : entity.getType().name());
            }
        }
        if (event.topic() == null && event.text() != null && !event.text().isBlank()) {
            for (String topic : knownTopics()) {
                if (event.text().contains(topic)) {
                    return event.enriched(topic, null, null);
                }
            }
        }
        return event;
    }

    /** 资源主题集合很小（演示库 8 条），直接全量读取做包含匹配即可。 */
    private Set<String> knownTopics() {
        Set<String> topics = new LinkedHashSet<>();
        for (ResourceEntity resource : resourceRepository.findAll()) {
            if (resource.getTopic() != null && !resource.getTopic().isBlank()) {
                topics.add(resource.getTopic());
            }
        }
        return topics;
    }
}
