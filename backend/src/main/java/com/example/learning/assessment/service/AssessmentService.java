package com.example.learning.assessment.service;

import com.example.learning.common.JsonUtils;
import com.example.learning.assessment.entity.AssessmentEntity;
import com.example.learning.recommend.entity.LearningEventEntity;
import com.example.learning.assessment.entity.QuizRecordEntity;
import com.example.learning.assessment.repository.AssessmentRepository;
import com.example.learning.recommend.repository.LearningEventRepository;
import com.example.learning.assessment.repository.QuizRecordRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.example.learning.profile.service.ProfileService;
import com.example.learning.path.service.PathService;

/**
 * 学习效果评估：聚合 quiz_records（知识掌握/效率/成长）与 learning_events（学习投入），
 * 计算四维得分（architecture.md §7：知识 0.4 + 投入 0.2 + 效率 0.2 + 成长 0.2），落 assessments，
 * 并把掌握度与难度档回写画像、触发路径动态调整。
 *
 * <p>没有数据就不编造：某个维度没有证据时给 0，并在报告里写清楚缺什么数据。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssessmentService {

    private static final int WINDOW_DAYS = 7;
    /** 每道题按 2 分钟为基准估算效率 */
    private static final double EXPECTED_MINUTES_PER_QUESTION = 2.0;

    private final QuizRecordRepository quizRecordRepository;
    private final LearningEventRepository learningEventRepository;
    private final AssessmentRepository assessmentRepository;
    private final ProfileService profileService;
    private final PathService pathService;
    private final JsonUtils jsonUtils;

    @Transactional
    public Map<String, Object> weeklyReport(Long studentId) {
        Instant since = Instant.now().minus(Duration.ofDays(WINDOW_DAYS));
        List<QuizRecordEntity> quizzes = quizRecordRepository.findByStudentIdOrderByCreatedAtDesc(studentId).stream()
                .filter(record -> record.getCreatedAt() == null || !record.getCreatedAt().isBefore(since))
                .toList();
        List<LearningEventEntity> events = learningEventRepository
                .findByStudentIdAndCreatedAtAfter(studentId, since);

        Stats stats = stats(quizzes, events);
        double knowledge = round(averageScore(quizzes));
        double effort = round(Math.min(100, events.size() * 8 + quizzes.size() * 12));
        double efficiency = round(efficiency(quizzes, stats));
        double growth = round(growth(quizzes));
        double scoreTotal = round(knowledge * 0.4 + effort * 0.2 + efficiency * 0.2 + growth * 0.2);

        Map<String, Object> dimensions = new LinkedHashMap<>();
        dimensions.put("knowledge", knowledge);
        dimensions.put("effort", effort);
        dimensions.put("efficiency", efficiency);
        dimensions.put("growth", growth);

        List<String> weakPoints = weakPoints(quizzes);
        String conclusion = conclusion(dimensions, stats, weakPoints);

        String period = currentPeriod();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("studentId", studentId);
        report.put("period", period);
        report.put("scoreTotal", scoreTotal);
        report.put("dimensions", dimensions);
        report.put("report", conclusion);
        report.put("stats", stats.toMap());
        report.put("weakPoints", weakPoints);
        report.put("generatedAt", Instant.now().toEpochMilli());

        AssessmentEntity entity = new AssessmentEntity();
        entity.setStudentId(studentId);
        entity.setPeriod(period);
        entity.setScoreTotal(scoreTotal);
        entity.setReportJson(jsonUtils.write(report));
        entity.setCreatedAt(Instant.now());
        assessmentRepository.save(entity);
        report.put("assessmentId", entity.getId());

        // 掌握度、难度档回写画像；再让路径按薄弱知识点动态调整
        profileService.recordAssessment(studentId, knowledge, growth - 50);
        try {
            pathService.adjustAfterAssessment(studentId, report);
        } catch (Exception e) {
            log.warn("评估后调整学习路径失败 student={}: {}", studentId, e.getMessage());
        }

        log.info("周评估完成 student={} period={} 综合={} 四维={}", studentId, period, scoreTotal, dimensions);
        return report;
    }

    private Stats stats(List<QuizRecordEntity> quizzes, List<LearningEventEntity> events) {
        int answered = 0;
        int durationSec = 0;
        for (QuizRecordEntity quiz : quizzes) {
            answered += answerCount(quiz.getAnswersJson());
            durationSec += quiz.getDurationSec() == null ? 0 : quiz.getDurationSec();
        }
        long activeDays = events.stream()
                .map(LearningEventEntity::getCreatedAt)
                .filter(java.util.Objects::nonNull)
                .map(created -> created.atZone(java.time.ZoneId.systemDefault()).toLocalDate())
                .distinct()
                .count();
        long completed = events.stream()
                .filter(e -> "resource_complete".equalsIgnoreCase(e.getEventType()))
                .count();
        return new Stats(quizzes.size(), answered, durationSec, events.size(), (int) activeDays, (int) completed);
    }

    private double averageScore(List<QuizRecordEntity> quizzes) {
        if (quizzes.isEmpty()) {
            return 0;
        }
        return quizzes.stream()
                .filter(q -> q.getScore() != null)
                .mapToDouble(QuizRecordEntity::getScore)
                .average()
                .orElse(0);
    }

    /** 效率 = 平均得分 × 基准用时 / 实际用时，最高 100。没有用时数据时直接取平均分。 */
    private double efficiency(List<QuizRecordEntity> quizzes, Stats stats) {
        if (quizzes.isEmpty() || stats.answered() == 0) {
            return 0;
        }
        double avgScore = averageScore(quizzes);
        if (stats.durationSec() <= 0) {
            return avgScore;
        }
        double actualMinutes = stats.durationSec() / 60.0;
        double expectedMinutes = stats.answered() * EXPECTED_MINUTES_PER_QUESTION;
        double ratio = Math.min(2.0, expectedMinutes / Math.max(1, actualMinutes));
        return Math.min(100, avgScore * ratio);
    }

    /** 成长 = 50 + (最近一半 - 较早一半) × 2；少于两次练习视为无证据。 */
    private double growth(List<QuizRecordEntity> quizzes) {
        List<QuizRecordEntity> scored = quizzes.stream()
                .filter(q -> q.getScore() != null)
                .toList();
        if (scored.size() < 2) {
            return 0;
        }
        int half = scored.size() / 2;
        double recent = scored.subList(0, half).stream().mapToDouble(QuizRecordEntity::getScore).average().orElse(0);
        double earlier = scored.subList(half, scored.size()).stream()
                .mapToDouble(QuizRecordEntity::getScore).average().orElse(0);
        return Math.max(0, Math.min(100, 50 + (recent - earlier) * 2));
    }

    /** 薄弱点只从低分练习的主题里取，不从事件文本猜。 */
    private List<String> weakPoints(List<QuizRecordEntity> quizzes) {
        List<String> points = new ArrayList<>();
        for (QuizRecordEntity quiz : quizzes) {
            if (quiz.getScore() != null && quiz.getScore() < 60 && quiz.getTopic() != null
                    && !points.contains(quiz.getTopic())) {
                points.add(quiz.getTopic());
            }
        }
        return points;
    }

    private String conclusion(Map<String, Object> dimensions, Stats stats, List<String> weakPoints) {
        double knowledge = (double) dimensions.get("knowledge");
        StringBuilder text = new StringBuilder();
        if (stats.quizCount() == 0) {
            text.append("本周期还没有练习记录，知识掌握与成长维度暂无证据。");
        } else {
            text.append("本周期完成 ").append(stats.quizCount()).append(" 次练习，平均得分 ")
                    .append(Math.round(knowledge * 10) / 10.0).append(" 分。");
        }
        text.append("学习行为 ").append(stats.eventCount()).append(" 次，覆盖 ")
                .append(stats.activeDays()).append(" 天，完成资源 ").append(stats.completed()).append(" 个。");
        if (weakPoints.isEmpty()) {
            text.append("暂未发现明显薄弱主题，可继续保持当前节奏。");
        } else {
            text.append("建议优先复习：").append(String.join("、", weakPoints)).append("。");
        }
        return text.toString();
    }

    private int answerCount(String answersJson) {
        if (answersJson == null || answersJson.isBlank()) {
            return 0;
        }
        try {
            JsonNode node = jsonUtils.read(answersJson, JsonNode.class);
            return node.isArray() ? node.size() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private String currentPeriod() {
        LocalDate today = LocalDate.now();
        WeekFields fields = WeekFields.of(Locale.CHINA);
        int week = today.get(fields.weekOfWeekBasedYear());
        return today.format(DateTimeFormatter.ofPattern("yyyy")) + "-W" + String.format("%02d", week);
    }

    private double round(double value) {
        return Math.round(value * 10) / 10.0;
    }

    /** 本周期原始计数，前端和排查都用得上。 */
    private record Stats(int quizCount, int answered, int durationSec,
                         int eventCount, int activeDays, int completed) {
        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("quizCount", quizCount);
            map.put("answeredQuestions", answered);
            map.put("durationSec", durationSec);
            map.put("eventCount", eventCount);
            map.put("activeDays", activeDays);
            map.put("completedResources", completed);
            return map;
        }
    }
}
