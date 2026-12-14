package com.example.learning.recommend;

import com.example.learning.config.RecommendationProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 实时兴趣窗口（Redis Hash，带时间衰减）。
 *
 * <p>存储结构：key = {@code rec:interest:{studentId}}，
 * field = {@code topic:递归算法 / kp:调用栈 / diff:hard / type:doc}，
 * value = {@code 累计得分|最后更新时间戳}。
 *
 * <p>为什么不用 ZSET：ZSET 的 score 没法「按成员各自的时间衰减」——
 * 每来一个事件都要把整张图的分数重新算一遍。这里在读取时按各自时间戳补算衰减，
 * 写入只做「读-改-写」单个字段，代价是 O(窗口大小)，而窗口本身很小（一个学生几十项）。
 *
 * <p>并发前提：Kafka 按 studentId 分区，同一学生的行为只会进同一个分区、
 * 被同一个消费者线程顺序处理，所以这里的读-改-写不存在并发覆盖。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InterestWindowService {

    public static final String KIND_TOPIC = "topic";
    public static final String KIND_KNOWLEDGE = "kp";
    public static final String KIND_DIFFICULTY = "diff";
    public static final String KIND_TYPE = "type";

    private static final String KEY_PREFIX = "rec:interest:";
    private static final Duration TTL = Duration.ofDays(14);
    /** 衰减后低于该值的兴趣点不再参与推荐，避免陈年信号长期霸榜 */
    private static final double MIN_SCORE = 0.03;
    private static final int MAX_ITEMS = 50;

    private final StringRedisTemplate stringRedisTemplate;
    private final RecommendationProperties properties;

    /** 吸收一条学习事件到兴趣窗口。 */
    public void apply(LearningEvent event) {
        if (event == null || event.studentId() == null) {
            return;
        }
        String key = KEY_PREFIX + event.studentId();
        Map<Object, Object> raw = stringRedisTemplate.opsForHash().entries(key);
        long now = System.currentTimeMillis();

        double weight = eventWeight(event.eventType()) * difficultyFactor(event.difficulty());
        // 知识点/难度/类型只做「佐证」，权重逐级递减，主导仍是主题
        Map<String, String> updates = new LinkedHashMap<>();
        bump(updates, raw, KIND_TOPIC, event.topic(), weight, now);
        for (String point : event.knowledgePoints()) {
            bump(updates, raw, KIND_KNOWLEDGE, point, weight * 0.8, now);
        }
        bump(updates, raw, KIND_DIFFICULTY, event.difficulty(), weight * 0.4, now);
        bump(updates, raw, KIND_TYPE, event.resourceType(), weight * 0.3, now);

        if (updates.isEmpty()) {
            return;
        }
        stringRedisTemplate.opsForHash().putAll(key, updates);
        stringRedisTemplate.expire(key, TTL);
        log.debug("兴趣窗口已更新 student={} event={} 字段数={}", event.studentId(), event.eventType(), updates.size());
    }

    /**
     * 读取兴趣窗口（已按各自时间戳衰减），按得分降序。
     * Redis 不可用时返回空列表：推荐接口据此降级，而不是抛 500。
     */
    public List<InterestItem> snapshot(Long studentId) {
        if (studentId == null) {
            return List.of();
        }
        try {
            Map<Object, Object> raw = stringRedisTemplate.opsForHash().entries(KEY_PREFIX + studentId);
            long now = System.currentTimeMillis();
            List<InterestItem> items = new ArrayList<>(raw.size());
            for (Map.Entry<Object, Object> entry : raw.entrySet()) {
                String field = String.valueOf(entry.getKey());
                int split = field.indexOf(':');
                if (split <= 0 || split == field.length() - 1) {
                    continue;
                }
                double score = decayed(String.valueOf(entry.getValue()), now);
                if (score < MIN_SCORE) {
                    continue;
                }
                items.add(new InterestItem(field.substring(0, split), field.substring(split + 1), round2(score)));
            }
            items.sort(Comparator.comparingDouble(InterestItem::score).reversed());
            return items.size() > MAX_ITEMS ? List.copyOf(items.subList(0, MAX_ITEMS)) : items;
        } catch (Exception e) {
            log.warn("读取兴趣窗口失败（Redis 不可用？） student={}: {}", studentId, e.getMessage());
            return List.of();
        }
    }

    /** 事件权重：完成 > 练习 > 提问 > 浏览。 */
    private double eventWeight(String eventType) {
        if (eventType == null) {
            return 1.0;
        }
        return switch (eventType.toLowerCase(Locale.ROOT)) {
            case "resource_complete", "quiz_submit" -> 3.0;
            case "tutor_question", "question_submit" -> 2.5;
            case "video_play", "resource_open" -> 1.0;
            case "study_start" -> 0.5;
            default -> 1.0;
        };
    }

    private double difficultyFactor(String difficulty) {
        if (difficulty == null) {
            return 1.0;
        }
        return switch (difficulty.toLowerCase(Locale.ROOT)) {
            case "hard" -> 1.3;
            case "medium" -> 1.1;
            default -> 1.0;
        };
    }

    private void bump(Map<String, String> updates, Map<Object, Object> raw,
                      String kind, String name, double increment, long now) {
        if (name == null || name.isBlank() || increment <= 0) {
            return;
        }
        String field = kind + ":" + name.trim();
        double base = decayed(String.valueOf(raw.getOrDefault(field, "")), now);
        updates.put(field, round2(base + increment) + "|" + now);
    }

    /** value = "累计得分|写入时间戳"，按半衰期做指数衰减。 */
    private double decayed(String value, long now) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        int split = value.lastIndexOf('|');
        if (split <= 0) {
            return 0;
        }
        try {
            double score = Double.parseDouble(value.substring(0, split));
            long timestamp = Long.parseLong(value.substring(split + 1));
            double halfLifeHours = Math.max(1, properties.getHalfLifeHours());
            double elapsedHours = Math.max(0, now - timestamp) / 3_600_000.0;
            return score * Math.pow(0.5, elapsedHours / halfLifeHours);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private double round2(double value) {
        return Math.round(value * 100) / 100.0;
    }

    /** 兴趣窗口中的一项。 */
    public record InterestItem(String kind, String name, double score) {
    }
}
