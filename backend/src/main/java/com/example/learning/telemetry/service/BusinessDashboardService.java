package com.example.learning.telemetry.service;

import com.example.learning.assessment.entity.AssessmentEntity;
import com.example.learning.assessment.repository.AssessmentRepository;
import com.example.learning.assessment.repository.QuizRecordRepository;
import com.example.learning.auth.repository.AuthUserRepository;
import com.example.learning.auth.service.AuthAuditService;
import com.example.learning.im.repository.ChatConversationRepository;
import com.example.learning.im.repository.ChatMessageRepository;
import com.example.learning.path.entity.PathNodeEntity;
import com.example.learning.path.repository.LearningPathRepository;
import com.example.learning.path.repository.PathNodeRepository;
import com.example.learning.profile.repository.StudentProfileRepository;
import com.example.learning.profile.repository.StudentRepository;
import com.example.learning.recommend.repository.LearningEventRepository;
import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.resource.entity.ResourceEntity.ResourceType;
import com.example.learning.resource.repository.ResourceRepository;
import com.example.learning.resource.service.TaskStatusService;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse.Chat;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse.Learning;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse.LearningMetrics;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse.Overview;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse.RecentResource;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse.ResourceStatusStat;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse.ResourceTypeStat;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse.TrendPoint;
import com.example.learning.telemetry.dto.response.MqMetricsResponse.TaskCounters;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 业务数据大屏聚合服务。
 *
 * <p>大屏展示的是“平台当前有什么”，因此全部指标直接读取业务表；
 * 不使用任何模拟数据。任务计数来自 Redis（与资源生成链路共用同一份计数）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BusinessDashboardService {

    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("MM-dd");
    private static final int TREND_DAYS = 7;

    private final StudentRepository studentRepository;
    private final ResourceRepository resourceRepository;
    private final LearningEventRepository learningEventRepository;
    private final ChatConversationRepository chatConversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final StudentProfileRepository studentProfileRepository;
    private final QuizRecordRepository quizRecordRepository;
    private final AssessmentRepository assessmentRepository;
    private final LearningPathRepository learningPathRepository;
    private final PathNodeRepository pathNodeRepository;
    private final AuthUserRepository authUserRepository;
    private final AuthAuditService authAuditService;
    private final LearningMetricsService learningMetricsService;
    private final TaskStatusService taskStatusService;

    @Transactional(readOnly = true)
    public BusinessDashboardResponse snapshot() {
        List<String> warnings = new ArrayList<>();
        List<TrendPoint> trends = buildTrends();

        TrendPoint today = trends.get(trends.size() - 1);
        long todayResources = today.resources();
        long todayLearningEvents = today.learningEvents();

        TaskCounters counters = taskCounters(warnings);
        double taskSuccessRate = rate(counters.done(), counters.done() + counters.failed());

        Overview overview = new Overview(
                studentRepository.count(),
                resourceRepository.count(),
                todayResources,
                learningEventRepository.count(),
                todayLearningEvents,
                counters.submitted(),
                counters.done(),
                counters.failed(),
                taskSuccessRate,
                authUserRepository.count(),
                authAuditService.countLogins(true, AuthAuditService.startOfToday()));

        Chat chat = new Chat(
                chatConversationRepository.count(),
                chatConversationRepository.countByType("GROUP"),
                chatConversationRepository.countByType("DIRECT"),
                chatMessageRepository.count(),
                today.messages());

        Learning learning = buildLearning();

        Map<String, Object> metricMap = learningMetricsService.metrics();
        LearningMetrics learningMetrics = new LearningMetrics(
                longValue(metricMap, "activeStudents"),
                longValue(metricMap, "resourceOpenCount"),
                longValue(metricMap, "resourceCompleteCount"),
                doubleValue(metricMap, "resourceCompletionRate"),
                doubleValue(metricMap, "quizAccuracy"),
                longValue(metricMap, "recommendationClickCount"),
                longValue(metricMap, "recommendationResultCount"),
                doubleValue(metricMap, "recommendationClickRate"));

        return new BusinessDashboardResponse(
                System.currentTimeMillis(),
                overview,
                learning,
                chat,
                buildResourceTypes(),
                buildResourceStatuses(),
                learningMetrics,
                trends,
                buildRecentResources(),
                warnings);
    }

    private Learning buildLearning() {
        long profileStudents = studentProfileRepository.countDistinctStudents();
        Long versionSum = studentProfileRepository.sumVersions();
        long profileVersionTotal = versionSum == null ? 0L : versionSum;
        Double avgConfidence = studentProfileRepository.averageConfidence();

        long quizResources = resourceRepository.countByType(ResourceType.QUIZ);
        long quizSubmissions = quizRecordRepository.count();
        Double avgQuizScore = quizRecordRepository.averageScore();

        long assessmentReports = assessmentRepository.count();
        Optional<AssessmentEntity> latestAssessment = assessmentRepository.findTopByOrderByCreatedAtDesc();
        double latestAssessmentScore = latestAssessment.map(AssessmentEntity::getScoreTotal).orElse(0d);
        String latestAssessmentPeriod = latestAssessment.map(AssessmentEntity::getPeriod).orElse("—");

        long paths = learningPathRepository.count();
        long pathNodes = pathNodeRepository.count();
        long pathNodesDone = pathNodeRepository.countByStatus(PathNodeEntity.NodeStatus.DONE);

        return new Learning(
                profileStudents,
                profileVersionTotal,
                round3(avgConfidence == null ? 0d : avgConfidence),
                quizResources,
                quizSubmissions,
                round1(avgQuizScore == null ? 0d : avgQuizScore),
                assessmentReports,
                round1(latestAssessmentScore),
                latestAssessmentPeriod == null || latestAssessmentPeriod.isBlank() ? "—" : latestAssessmentPeriod,
                paths,
                pathNodes,
                pathNodesDone,
                rate(pathNodesDone, pathNodes));
    }

    private List<ResourceTypeStat> buildResourceTypes() {
        long total = resourceRepository.count();
        List<ResourceTypeStat> result = new ArrayList<>();
        for (ResourceType type : List.of(ResourceType.DOC, ResourceType.MINDMAP, ResourceType.QUIZ,
                ResourceType.READING, ResourceType.VIDEO_SCRIPT, ResourceType.CODE)) {
            long count = resourceRepository.countByType(type);
            result.add(new ResourceTypeStat(type.name(), resourceTypeLabel(type), count, rate(count, total)));
        }
        return result;
    }

    private List<ResourceStatusStat> buildResourceStatuses() {
        long total = resourceRepository.count();
        List<ResourceStatusStat> result = new ArrayList<>();
        for (String status : List.of("PUBLISHED", "IN_REVIEW", "DRAFT", "REJECTED")) {
            long count = resourceRepository.countByStatus(status);
            result.add(new ResourceStatusStat(status, resourceStatusLabel(status), count, rate(count, total)));
        }
        return result;
    }

    private List<RecentResource> buildRecentResources() {
        return resourceRepository.findTop6ByOrderByCreatedAtDesc().stream()
                .map(r -> new RecentResource(
                        r.getId() == null ? 0L : r.getId(),
                        r.getType() == null ? "" : r.getType().name(),
                        resourceTypeLabel(r.getType()),
                        r.getTopic() == null ? "未命名资源" : r.getTopic(),
                        r.getStatus() == null ? "PUBLISHED" : r.getStatus(),
                        r.getStudentId(),
                        r.getCreatedAt() == null ? 0L : r.getCreatedAt().toEpochMilli()))
                .toList();
    }

    private List<TrendPoint> buildTrends() {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        List<TrendPoint> points = new ArrayList<>(TREND_DAYS);
        for (int i = TREND_DAYS - 1; i >= 0; i--) {
            LocalDate day = today.minusDays(i);
            Instant from = day.atStartOfDay(zone).toInstant();
            Instant to = day.plusDays(1).atStartOfDay(zone).toInstant();
            points.add(new TrendPoint(
                    day.format(DAY_LABEL),
                    resourceRepository.countByCreatedAtBetween(from, to),
                    learningEventRepository.countByCreatedAtBetween(from, to),
                    chatMessageRepository.countByCreatedAtBetween(from, to)));
        }
        return points;
    }

    private TaskCounters taskCounters(List<String> warnings) {
        try {
            TaskCounters counters = taskStatusService.counters();
            return counters == null ? new TaskCounters(0, 0, 0) : counters;
        } catch (Exception e) {
            log.warn("业务大屏读取任务计数失败，已降级为 0: {}", e.getMessage());
            warnings.add("Redis 任务计数暂不可用，任务提交与成功率本次按 0 展示");
            return new TaskCounters(0, 0, 0);
        }
    }

    private String resourceTypeLabel(ResourceType type) {
        if (type == null) {
            return "未知";
        }
        return switch (type) {
            case DOC -> "课程文档";
            case MINDMAP -> "思维导图";
            case QUIZ -> "练习题库";
            case READING -> "拓展阅读";
            case VIDEO_SCRIPT -> "视频脚本";
            case CODE -> "代码案例";
        };
    }

    private String resourceStatusLabel(String status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case "PUBLISHED" -> "已发布";
            case "IN_REVIEW" -> "审核中";
            case "DRAFT" -> "草稿";
            case "REJECTED" -> "已驳回";
            default -> status;
        };
    }

    private long longValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private double doubleValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof Number number ? number.doubleValue() : 0d;
    }

    private double rate(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0d;
        }
        return round1(numerator * 100d / denominator);
    }

    private double round1(double value) {
        return Math.round(value * 10d) / 10d;
    }

    private double round3(double value) {
        return Math.round(value * 1000d) / 1000d;
    }
}
