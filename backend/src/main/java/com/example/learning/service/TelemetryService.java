package com.example.learning.service;

import com.example.learning.common.JsonUtils;
import com.example.learning.entity.LearningEventEntity;
import com.example.learning.repository.LearningEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * 行为埋点服务：接收前端学习行为事件并持久化到 learning_events。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TelemetryService {

    private final LearningEventRepository eventRepository;
    private final JsonUtils jsonUtils;

    @Transactional
    public void record(Long studentId, String eventType, Object payload) {
        LearningEventEntity event = new LearningEventEntity();
        event.setStudentId(studentId);
        event.setEventType(eventType);
        event.setPayloadJson(payload == null ? null : jsonUtils.write(payload));
        event.setCreatedAt(Instant.now());
        eventRepository.save(event);
        log.debug("telemetry persisted student={} event={}", studentId, eventType);
    }
}
