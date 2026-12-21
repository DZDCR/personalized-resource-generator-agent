package com.example.learning.telemetry.service;

import com.example.learning.common.JsonUtils;
import com.example.learning.recommend.entity.LearningEventEntity;
import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.recommend.LearningEvent;
import com.example.learning.recommend.LearningEventPublisher;
import com.example.learning.recommend.RecommendationService;
import com.example.learning.recommend.repository.LearningEventRepository;
import com.example.learning.resource.repository.ResourceRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import com.example.learning.profile.service.ProfileService;

/**
 * 行为埋点服务：接收前端学习行为事件并持久化到 learning_events。
 *
 * <p>同时把事件投递到 Kafka（learning.event），供实时推荐消费。
 * 投递是旁路：Kafka 不可用时这里只记日志，埋点接口本身照常返回成功。
 *
 * <p>「资源完成」除了喂推荐，还会回写画像的行为曝光度与最近主题；
 * 掌握度只由练习成绩驱动（见 QuizController），避免把「打开/完成」当成「学会」。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TelemetryService {

    private final LearningEventRepository eventRepository;
    private final ResourceRepository resourceRepository;
    private final ProfileService profileService;
    private final JsonUtils jsonUtils;
    private final LearningEventPublisher eventPublisher;
    private final RecommendationService recommendationService;

    @Transactional
    public void record(Long studentId, String eventType, Object payload) {
        LearningEventEntity event = new LearningEventEntity();
        event.setStudentId(studentId);
        event.setEventType(eventType);
        event.setPayloadJson(payload == null ? null : jsonUtils.write(payload));
        event.setCreatedAt(Instant.now());
        eventRepository.save(event);
        log.debug("telemetry persisted student={} event={}", studentId, eventType);
        eventPublisher.publish(LearningEvent.fromTelemetry(studentId, eventType, payload));

        if ("resource_complete".equalsIgnoreCase(eventType)) {
            try {
                Long resourceId = resourceIdOf(payload);
                recommendationService.markDone(studentId, resourceId);
                recordCompletion(studentId, payload);
            } catch (Exception e) {
                // 画像回写失败不能把埋点接口打成 500：行为已经落库，重算可以事后补
                log.warn("资源完成回写画像失败 student={}: {}", studentId, e.getMessage());
            }
        }
    }

    private Long resourceIdOf(Object payload) {
        Map<?, ?> map = payload instanceof Map<?, ?> value ? value : Map.of();
        return number(map.get("resourceId"));
    }

    private void recordCompletion(Long studentId, Object payload) {
        Map<?, ?> map = payload instanceof Map<?, ?> value ? value : Map.of();
        Long resourceId = number(map.get("resourceId"));
        ResourceEntity resource = resourceId == null ? null
                : resourceRepository.findById(resourceId).orElse(null);
        String topic = resource != null ? resource.getTopic() : text(map.get("topic"));
        Integer knowledgePointCount = resource == null ? null : knowledgePointCount(resource.getMetaJson());
        profileService.recordResourceCompletion(studentId, topic, knowledgePointCount);
    }

    private Integer knowledgePointCount(String metaJson) {
        if (metaJson == null || metaJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = jsonUtils.read(metaJson, JsonNode.class);
            if (node.isArray()) {
                return node.size();
            }
            JsonNode points = node.path("knowledgePoints");
            return points.isArray() ? points.size() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String text(Object value) {
        if (value == null) {
            return null;
        }
        String result = String.valueOf(value).trim();
        return result.isEmpty() ? null : result;
    }

    private Long number(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
