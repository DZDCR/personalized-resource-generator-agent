package com.example.learning.telemetry.service;

import com.example.learning.recommend.entity.LearningEventEntity;
import com.example.learning.assessment.entity.QuizRecordEntity;
import com.example.learning.recommend.entity.RecommendationResultEntity;
import com.example.learning.recommend.repository.LearningEventRepository;
import com.example.learning.assessment.repository.QuizRecordRepository;
import com.example.learning.recommend.repository.RecommendationResultRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 学习指标：复用运维大屏「采集 → 落库 → SSE → 展示」框架。
 *
 * <p>数据全部来自已落库的真实行为表（learning_events / quiz_records / recommendation_result），
 * 不做任何模拟值；某个指标缺少分母时返回 0 并在返回体里保留分母，便于判断「是真的 0 还是没数据」。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LearningMetricsService {

    private static final int WINDOW_DAYS = 7;
    private static final Duration ACTIVE_WINDOW = Duration.ofHours(24);

    private final LearningEventRepository eventRepository;
    private final QuizRecordRepository quizRecordRepository;
    private final RecommendationResultRepository recommendationResultRepository;

    public Map<String, Object> metrics() {
        Instant now = Instant.now();
        Instant weekAgo = now.minus(Duration.ofDays(WINDOW_DAYS));
        Instant activeSince = now.minus(ACTIVE_WINDOW);

        long opens = 0;
        long completions = 0;
        long recommendationClicks = 0;
        for (LearningEventEntity event : eventRepository.findAll()) {
            Instant createdAt = event.getCreatedAt();
            if (createdAt == null) {
                continue;
            }
            if (createdAt.isBefore(weekAgo)) {
                continue;
            }
            String type = event.getEventType() == null ? "" : event.getEventType().toLowerCase();
            switch (type) {
                case "resource_open" -> opens++;
                case "resource_complete" -> completions++;
                case "recommendation_click" -> recommendationClicks++;
                default -> {
                }
            }
        }
        // 活跃学生数按 24 小时窗口精确去重
        long activeStudents = eventRepository.findAll().stream()
                .filter(e -> e.getCreatedAt() != null && !e.getCreatedAt().isBefore(activeSince))
                .map(LearningEventEntity::getStudentId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .count();

        double completionRate = opens == 0 ? 0 : Math.min(100, completions * 100.0 / opens);
        double quizAccuracy = quizRecordRepository.findAll().stream()
                .filter(q -> q.getCreatedAt() != null && !q.getCreatedAt().isBefore(weekAgo))
                .filter(q -> q.getScore() != null)
                .mapToDouble(QuizRecordEntity::getScore)
                .average()
                .orElse(0);
        long recommendations = recommendationResultRepository.findAll().stream()
                .filter(r -> r.getCreatedAt() != null && !r.getCreatedAt().isBefore(weekAgo))
                .count();
        double clickRate = recommendations == 0 ? 0
                : Math.min(100, recommendationClicks * 100.0 / recommendations);

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("generatedAt", now.toEpochMilli());
        metrics.put("windowDays", WINDOW_DAYS);
        metrics.put("activeStudents", activeStudents);
        metrics.put("resourceOpenCount", opens);
        metrics.put("resourceCompleteCount", completions);
        metrics.put("resourceCompletionRate", round(completionRate));
        metrics.put("quizAccuracy", round(quizAccuracy));
        metrics.put("recommendationClickCount", recommendationClicks);
        metrics.put("recommendationResultCount", recommendations);
        metrics.put("recommendationClickRate", round(clickRate));
        return metrics;
    }

    private double round(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
