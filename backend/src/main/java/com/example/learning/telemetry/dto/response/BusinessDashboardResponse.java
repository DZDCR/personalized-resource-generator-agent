package com.example.learning.telemetry.dto.response;

import java.util.List;

/**
 * 业务数据大屏快照。
 *
 * <p>所有数值都来自业务表的实时聚合（MySQL / Redis），不做任何演示用的模拟值；
 * 某个表没有数据时对应计数就是 0，并在 {@code warnings} 里说明降级原因。</p>
 */
public record BusinessDashboardResponse(
        long generatedAt,
        Overview overview,
        Learning learning,
        Chat chat,
        List<ResourceTypeStat> resourceTypes,
        List<ResourceStatusStat> resourceStatuses,
        LearningMetrics learningMetrics,
        List<TrendPoint> trends,
        List<RecentResource> recentResources,
        List<String> warnings
) {

    /** 平台整体业务量。 */
    public record Overview(
            long students,
            long resources,
            long todayResources,
            long learningEvents,
            long todayLearningEvents,
            long taskSubmitted,
            long taskDone,
            long taskFailed,
            double taskSuccessRate,
            long platformUsers,
            long todayLogins
    ) {
    }

    /** 画像 / 题库 / 评估 / 路径四个学习业务。 */
    public record Learning(
            long profileStudents,
            long profileVersionTotal,
            double profileAvgConfidence,
            long quizResources,
            long quizSubmissions,
            double quizAvgScore,
            long assessmentReports,
            double latestAssessmentScore,
            String latestAssessmentPeriod,
            long paths,
            long pathNodes,
            long pathNodesDone,
            double pathCompletionRate
    ) {
    }

    /** 聊天活跃度。 */
    public record Chat(
            long total,
            long groups,
            long direct,
            long messages,
            long todayMessages
    ) {
    }

    public record ResourceTypeStat(String type, String label, long count, double percent) {
    }

    public record ResourceStatusStat(String status, String label, long count, double percent) {
    }

    /** 近 7 天学习行为指标（复用 LearningMetricsService 的统计口径）。 */
    public record LearningMetrics(
            long activeStudents,
            long resourceOpenCount,
            long resourceCompleteCount,
            double resourceCompletionRate,
            double quizAccuracy,
            long recommendationClickCount,
            long recommendationResultCount,
            double recommendationClickRate
    ) {
    }

    /** 单日趋势点，date 形如 MM-dd。 */
    public record TrendPoint(String date, long resources, long learningEvents, long messages) {
    }

    public record RecentResource(
            long id,
            String type,
            String label,
            String topic,
            String status,
            Long studentId,
            long createdAt
    ) {
    }
}
