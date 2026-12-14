package com.example.learning.recommend;

import com.example.learning.common.JsonUtils;
import com.example.learning.config.LearningKafkaProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 学习行为事件生产者。
 *
 * <p>两个刻意的设计：
 * <ol>
 *   <li>投递丢到虚拟线程池里：Kafka 不可用时 producer 会在 max.block.ms 内等元数据，
 *       直接在请求线程里 send 会把埋点/答疑接口拖慢两秒；</li>
 *   <li>异常只记日志不抛出：行为事件是旁路数据，绝不能因为它把主流程打成 500。</li>
 * </ol>
 */
@Slf4j
@Component
public class LearningEventPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final JsonUtils jsonUtils;
    private final LearningKafkaProperties properties;
    private final KafkaAvailabilityProbe probe;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public LearningEventPublisher(KafkaTemplate<String, String> kafkaTemplate,
                                  JsonUtils jsonUtils,
                                  LearningKafkaProperties properties,
                                  KafkaAvailabilityProbe probe) {
        this.kafkaTemplate = kafkaTemplate;
        this.jsonUtils = jsonUtils;
        this.properties = properties;
        this.probe = probe;
    }

    public void publish(LearningEvent event) {
        if (!properties.isEnabled() || event == null || event.studentId() == null) {
            return;
        }
        executor.execute(() -> send(event));
    }

    private void send(LearningEvent event) {
        String payload;
        try {
            payload = jsonUtils.write(event);
        } catch (Exception e) {
            log.warn("学习事件序列化失败 type={} student={}: {}", event.eventType(), event.studentId(), e.getMessage());
            return;
        }
        try {
            kafkaTemplate.send(properties.getLearningTopic(), String.valueOf(event.studentId()), payload)
                    .whenComplete((result, error) -> {
                        if (error != null) {
                            probe.markFailure(error);
                            log.warn("学习事件投递失败（已降级，不影响业务） type={} student={}: {}",
                                    event.eventType(), event.studentId(), error.getMessage());
                        } else {
                            probe.markSuccess();
                            log.debug("学习事件已投递 type={} student={} partition={} offset={}",
                                    event.eventType(), event.studentId(),
                                    result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
                        }
                    });
        } catch (Exception e) {
            probe.markFailure(e);
            log.warn("学习事件投递异常（已降级） type={} student={}: {}", event.eventType(), event.studentId(), e.getMessage());
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
