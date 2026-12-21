package com.example.learning.recommend.dto.response;

import java.time.Instant;
import java.util.List;

/**
 * 实时推荐结果。
 *
 * <p>degraded 的语义必须明确：为 true 表示「这次结果不能当作最新状态看」——
 * 可能是 Kafka 不可用（新行为没进来），也可能最终没有可推荐的资源。
 * 冷启动、画像兜底属于正常的降级召回策略，通过 {@code source} 区分，不算故障。
 * 前端据此显示提示，绝不能把空列表渲染成「暂时没有推荐」了事。
 *
 * @param source         结果来源：cache / recompute / profile_fallback / cold_start / empty
 * @param kafkaAvailable Kafka 是否可用（探测 + 最近一次投递/消费结果）
 * @param interests      当前兴趣窗口（主题/知识点/难度/类型，已做时间衰减）
 */
public record RecommendationResponse(
        long studentId,
        long generatedAt,
        boolean degraded,
        boolean kafkaAvailable,
        String source,
        String message,
        List<InterestItem> interests,
        List<RecommendationItem> items
) {

    public record InterestItem(String kind, String name, double score) {
    }

    public record RecommendationItem(
            Long resourceId,
            String topic,
            String type,
            String difficulty,
            double score,
            String reason,
            Instant createdAt
    ) {
    }

    /** 只保留前 limit 条（缓存里可能存了更多）。 */
    public RecommendationResponse limitedTo(int limit) {
        if (limit <= 0 || items.size() <= limit) {
            return this;
        }
        return new RecommendationResponse(studentId, generatedAt, degraded, kafkaAvailable,
                source, message, interests, List.copyOf(items.subList(0, limit)));
    }
}
