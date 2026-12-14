package com.example.learning.recommend;

import com.example.learning.common.JsonUtils;
import com.example.learning.config.RecommendationProperties;
import com.example.learning.dto.response.RecommendationResponse;
import com.example.learning.dto.response.RecommendationResponse.RecommendationItem;
import com.example.learning.entity.RecommendationResultEntity;
import com.example.learning.entity.ResourceEntity;
import com.example.learning.recommend.InterestWindowService.InterestItem;
import com.example.learning.repository.RecommendationResultRepository;
import com.example.learning.repository.ResourceRepository;
import com.example.learning.service.ProfileService;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 召回排序：用兴趣窗口给候选资源打分。
 *
 * <p>打分是「主题为主、其余佐证」的加权和（权重写死在常量里，便于解释）：
 * 主题 0.45 + 知识点 0.20 + 难度 0.15 + 类型 0.12 + 新鲜度 0.08。
 * 没有命中任何兴趣信号的资源直接不召回 —— 宁可少推，也不拿随机结果填满列表。
 *
 * <p>结果同时写两处：Redis {@code rec:user:{id}}（读路径）与
 * {@code recommendation_result}（排查用，能回答「为什么推了这条」）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendationService {

    private static final String CACHE_PREFIX = "rec:user:";
    /** 资源完成后 7 天内不再推荐同一资源 */
    private static final String DONE_PREFIX = "rec:done:";
    /** 「不感兴趣」负反馈，7 天内降权/屏蔽 */
    private static final String NEGATIVE_PREFIX = "rec:negative:";
    private static final Duration FEEDBACK_TTL = Duration.ofDays(7);
    /** 同主题最多 2 条、同类型最多 3 条 */
    private static final int MAX_PER_TOPIC = 2;
    private static final int MAX_PER_TYPE = 3;
    private static final double TOPIC_WEIGHT = 0.45;
    private static final double KNOWLEDGE_WEIGHT = 0.20;
    private static final double DIFFICULTY_WEIGHT = 0.15;
    private static final double TYPE_WEIGHT = 0.12;
    private static final double FRESHNESS_WEIGHT = 0.08;
    /** 低于该分数视为「没有命中兴趣」，不进入推荐列表 */
    private static final double MIN_RECALL_SCORE = 0.05;
    private static final double FRESHNESS_WINDOW_DAYS = 60;

    private final StringRedisTemplate stringRedisTemplate;
    private final JsonUtils jsonUtils;
    private final ResourceRepository resourceRepository;
    private final RecommendationResultRepository resultRepository;
    private final InterestWindowService interestWindowService;
    private final RecommendationProperties properties;
    private final KafkaAvailabilityProbe kafkaProbe;
    private final ProfileService profileService;

    /** 读路径：先缓存，缓存缺失就用当前兴趣窗口现算（绝不返回造出来的数据）。 */
    public RecommendationResponse get(Long studentId, int limit) {
        int safeLimit = limit > 0 ? Math.min(limit, 100) : properties.getLimit();
        String key = CACHE_PREFIX + studentId;
        try {
            String cached = stringRedisTemplate.opsForValue().get(key);
            if (cached != null) {
                RecommendationResponse response = jsonUtils.read(cached, RecommendationResponse.class);
                if (response != null) {
                    return withFreshKafkaState(response, safeLimit);
                }
            }
        } catch (Exception e) {
            log.debug("读取推荐缓存失败 student={}: {}", studentId, e.getMessage());
        }
        return recompute(studentId, "api");
    }

    /**
     * 缓存里存着写入时的 kafkaAvailable，直接返回会让「Kafka 已经挂了」这件事
     * 一直看不到（看起来一切正常）。所以命中缓存时重新探测一次，只覆盖可用性相关的字段。
     */
    private RecommendationResponse withFreshKafkaState(RecommendationResponse cached, int limit) {
        boolean kafkaAvailable = kafkaProbe.isAvailable();
        if (kafkaAvailable == cached.kafkaAvailable()) {
            return cached.limitedTo(limit);
        }
        String message = cached.message();
        if (!cached.items().isEmpty()) {
            if (kafkaAvailable) {
                message = "已按最近 " + (int) properties.getHalfLifeHours() + " 小时半衰期的兴趣窗口实时计算。";
            } else {
                message = "Kafka 当前不可用："
                        + (kafkaProbe.lastError() == null ? "无法连接 broker" : kafkaProbe.lastError())
                        + "。下面是按已记录的行为算出的结果，新行为不会立刻改变推荐。";
            }
        }
        return new RecommendationResponse(cached.studentId(), cached.generatedAt(),
                cached.items().isEmpty() || !kafkaAvailable, kafkaAvailable,
                cached.source(), message, cached.interests(), cached.items()).limitedTo(limit);
    }

    /** 重算并落库/写缓存。Kafka 消费端每处理一条事件就会调一次。 */
    public RecommendationResponse recompute(Long studentId, String trigger) {
        long now = System.currentTimeMillis();
        boolean kafkaAvailable = kafkaProbe.isAvailable();

        List<InterestItem> interests = interestWindowService.snapshot(studentId);
        if (interests.isEmpty()) {
            return new RecommendationResponse(studentId, now, true, kafkaAvailable, "empty",
                    "还没有学习行为事件，暂时无法生成推荐：先到「学习资源」打开/完成一个资源，或向智能辅导提一个问题。",
                    List.of(), List.of());
        }

        Map<String, Double> topicAffinity = affinity(interests, InterestWindowService.KIND_TOPIC);
        Map<String, Double> knowledgeAffinity = affinity(interests, InterestWindowService.KIND_KNOWLEDGE);
        Map<String, Double> difficultyAffinity = affinity(interests, InterestWindowService.KIND_DIFFICULTY);
        Map<String, Double> typeAffinity = affinity(interests, InterestWindowService.KIND_TYPE);

        String targetDifficulty = profileService.getDifficultyLevel(studentId);
        List<Scored> scored = new ArrayList<>();
        for (ResourceEntity resource : candidateResources(studentId)) {
            Scored item = score(resource, topicAffinity, knowledgeAffinity, difficultyAffinity,
                    typeAffinity, targetDifficulty);
            if (item != null) {
                scored.add(item);
            }
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed());
        // 配额在排序后执行：同一主题最多 2 条、同一类型最多 3 条，
        // 避免某个主题生成了一整套六类资源就把推荐位全部占满。
        List<Scored> top = applyQuotas(scored, properties.getLimit());

        List<RecommendationItem> items = top.stream()
                .map(s -> new RecommendationItem(s.resource().getId(), s.resource().getTopic(),
                        s.resource().getType() == null ? null : s.resource().getType().name(),
                        s.resource().getDifficulty(), round3(s.score()), s.reason(),
                        s.resource().getCreatedAt()))
                .toList();

        boolean degraded = items.isEmpty() || !kafkaAvailable;
        String message;
        if (items.isEmpty()) {
            message = "兴趣窗口已有记录，但当前资源库里没有匹配的内容（尝试先在学习资源页生成一套资源）。";
        } else if (!kafkaAvailable) {
            message = "Kafka 当前不可用：" + (kafkaProbe.lastError() == null ? "无法连接 broker" : kafkaProbe.lastError())
                    + "。下面是按已记录的行为算出的结果，新行为不会立刻改变推荐。";
        } else {
            message = "已按最近 " + (int) properties.getHalfLifeHours() + " 小时半衰期的兴趣窗口实时计算。";
        }

        RecommendationResponse response = new RecommendationResponse(
                studentId, now, degraded, kafkaAvailable, "recompute", message,
                toView(interests), items);

        persist(studentId, top, trigger);
        cache(studentId, response);
        return response;
    }

    /**
     * 候选集：只看已发布资源；按「主题 + 类型」去重只留最新一条；
     * 再剔除 7 天内已完成或标记「不感兴趣」的资源。
     */
    private List<ResourceEntity> candidateResources(Long studentId) {
        Map<String, ResourceEntity> latest = new HashMap<>();
        for (ResourceEntity resource : resourceRepository.findAll()) {
            if (resource.getStudentId() != null && !resource.getStudentId().equals(studentId)) {
                continue;
            }
            String status = resource.getStatus();
            if (status != null && !"PUBLISHED".equalsIgnoreCase(status)) {
                continue;
            }
            String key = normalize(resource.getTopic()) + "|"
                    + (resource.getType() == null ? "" : resource.getType().name());
            ResourceEntity existing = latest.get(key);
            if (existing == null || isNewer(resource, existing)) {
                latest.put(key, resource);
            }
        }

        Set<Long> done = feedbackIds(DONE_PREFIX + studentId);
        Set<Long> negative = feedbackIds(NEGATIVE_PREFIX + studentId);
        List<ResourceEntity> candidates = new ArrayList<>(latest.size());
        for (ResourceEntity resource : latest.values()) {
            if (done.contains(resource.getId()) || negative.contains(resource.getId())) {
                continue;
            }
            candidates.add(resource);
        }
        return candidates;
    }

    private boolean isNewer(ResourceEntity candidate, ResourceEntity existing) {
        Instant a = candidate.getCreatedAt();
        Instant b = existing.getCreatedAt();
        if (a != null && b != null && !a.equals(b)) {
            return a.isAfter(b);
        }
        return candidate.getId() != null && existing.getId() != null && candidate.getId() > existing.getId();
    }

    /** 读取 Redis 里的反馈记录（field=资源 id，value=时间戳），只保留 7 天内的。 */
    private Set<Long> feedbackIds(String key) {
        Set<Long> ids = new java.util.LinkedHashSet<>();
        try {
            Map<Object, Object> raw = stringRedisTemplate.opsForHash().entries(key);
            long now = System.currentTimeMillis();
            for (Map.Entry<Object, Object> entry : raw.entrySet()) {
                long timestamp = parseLong(String.valueOf(entry.getValue()), now);
                if (now - timestamp <= FEEDBACK_TTL.toMillis()) {
                    Long id = parseLongOrNull(String.valueOf(entry.getKey()));
                    if (id != null) {
                        ids.add(id);
                    }
                }
            }
        } catch (Exception e) {
            log.debug("读取推荐反馈失败 key={}: {}", key, e.getMessage());
        }
        return ids;
    }

    /** 资源完成：7 天内不再推荐，并让缓存立即失效。 */
    public void markDone(Long studentId, Long resourceId) {
        if (studentId == null || resourceId == null) {
            return;
        }
        try {
            String key = DONE_PREFIX + studentId;
            stringRedisTemplate.opsForHash().put(key, String.valueOf(resourceId),
                    String.valueOf(System.currentTimeMillis()));
            stringRedisTemplate.expire(key, FEEDBACK_TTL);
            stringRedisTemplate.delete(CACHE_PREFIX + studentId);
        } catch (Exception e) {
            log.warn("记录已完成资源失败 student={} resource={}: {}", studentId, resourceId, e.getMessage());
        }
    }

    /** 「不感兴趣」负反馈：7 天内屏蔽该资源并立即重算。 */
    public RecommendationResponse markNotInterested(Long studentId, Long resourceId) {
        if (studentId != null && resourceId != null) {
            try {
                String key = NEGATIVE_PREFIX + studentId;
                stringRedisTemplate.opsForHash().put(key, String.valueOf(resourceId),
                        String.valueOf(System.currentTimeMillis()));
                stringRedisTemplate.expire(key, FEEDBACK_TTL);
                stringRedisTemplate.delete(CACHE_PREFIX + studentId);
            } catch (Exception e) {
                log.warn("记录负反馈失败 student={} resource={}: {}", studentId, resourceId, e.getMessage());
            }
        }
        return recompute(studentId, "feedback:not_interested");
    }

    private List<Scored> applyQuotas(List<Scored> scored, int limit) {
        Map<String, Integer> topicCount = new HashMap<>();
        Map<String, Integer> typeCount = new HashMap<>();
        List<Scored> result = new ArrayList<>();
        for (Scored item : scored) {
            String topic = normalize(item.resource().getTopic());
            String type = item.resource().getType() == null ? "" : item.resource().getType().name();
            if (topicCount.getOrDefault(topic, 0) >= MAX_PER_TOPIC) {
                continue;
            }
            if (typeCount.getOrDefault(type, 0) >= MAX_PER_TYPE) {
                continue;
            }
            topicCount.merge(topic, 1, Integer::sum);
            typeCount.merge(type, 1, Integer::sum);
            result.add(item);
            if (result.size() >= limit) {
                break;
            }
        }
        return result;
    }

    private long parseLong(String value, long fallback) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private Long parseLongOrNull(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Scored score(ResourceEntity resource,
                         Map<String, Double> topicAffinity,
                         Map<String, Double> knowledgeAffinity,
                         Map<String, Double> difficultyAffinity,
                         Map<String, Double> typeAffinity,
                         String targetDifficulty) {
        List<String> signals = new ArrayList<>();

        double topicMatch = topicAffinity.getOrDefault(normalize(resource.getTopic()), 0.0);
        if (topicMatch > 0) {
            signals.add("主题「" + resource.getTopic() + "」");
        }

        double knowledgeMatch = 0;
        for (String point : knowledgePoints(resource)) {
            knowledgeMatch = Math.max(knowledgeMatch, knowledgeAffinity.getOrDefault(normalize(point), 0.0));
        }
        if (knowledgeMatch > 0) {
            signals.add("知识点匹配");
        }

        double difficultyMatch = difficultyAffinity.getOrDefault(normalize(resource.getDifficulty()), 0.0);
        if (difficultyMatch > 0 && resource.getDifficulty() != null) {
            signals.add("难度 " + resource.getDifficulty());
        }

        double typeMatch = typeAffinity.getOrDefault(normalize(resource.getType() == null ? null : resource.getType().name()), 0.0);
        if (typeMatch > 0) {
            signals.add("偏好类型 " + resource.getType().name());
        }

        double freshness = freshness(resource.getCreatedAt()) * FRESHNESS_WEIGHT;

        // 难度递进：画像里维护的难度档是「当前该练什么」，完全匹配加分、差一档小加分、
        // 差两档以上扣分，避免刚入门就被硬核资源淹没。
        double progression = difficultyProgression(resource.getDifficulty(), targetDifficulty);
        if (progression > 0) {
            signals.add("难度贴近当前档位 " + targetDifficulty);
        }

        double score = topicMatch * TOPIC_WEIGHT
                + knowledgeMatch * KNOWLEDGE_WEIGHT
                + difficultyMatch * DIFFICULTY_WEIGHT
                + typeMatch * TYPE_WEIGHT
                + freshness
                + progression;
        if (score < MIN_RECALL_SCORE || signals.isEmpty()) {
            return null;
        }
        return new Scored(resource, score, String.join(" · ", signals));
    }

    /** 权重归一化到 0~1：绝对分值只有相对意义，直接乘权重会让最近活跃的学生整体偏高。 */
    private Map<String, Double> affinity(List<InterestItem> interests, String kind) {
        Map<String, Double> raw = new HashMap<>();
        for (InterestItem item : interests) {
            if (kind.equals(item.kind())) {
                raw.merge(normalize(item.name()), item.score(), Math::max);
            }
        }
        double max = raw.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
        if (max <= 0) {
            return Map.of();
        }
        Map<String, Double> normalized = new HashMap<>();
        raw.forEach((key, value) -> normalized.put(key, value / max));
        return normalized;
    }

    private double freshness(Instant createdAt) {
        if (createdAt == null) {
            return 0;
        }
        double days = Duration.between(createdAt, Instant.now()).toHours() / 24.0;
        return Math.max(0, 1 - days / FRESHNESS_WINDOW_DAYS);
    }

    /** 难度档位差：0 档 +0.08，1 档 +0.03，≥2 档 -0.06。 */
    private double difficultyProgression(String resourceDifficulty, String targetDifficulty) {
        int resourceLevel = difficultyLevel(resourceDifficulty);
        int targetLevel = difficultyLevel(targetDifficulty);
        if (resourceLevel == 0 || targetLevel == 0) {
            return 0;
        }
        int gap = Math.abs(resourceLevel - targetLevel);
        return switch (gap) {
            case 0 -> 0.08;
            case 1 -> 0.03;
            default -> -0.06;
        };
    }

    private int difficultyLevel(String value) {
        if (value == null) {
            return 0;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "easy" -> 1;
            case "medium" -> 2;
            case "hard" -> 3;
            default -> 0;
        };
    }

    /** metaJson 可能是 ["知识点"] 也可能是 {"knowledgePoints":[...]}，两种都认。 */
    private Set<String> knowledgePoints(ResourceEntity resource) {
        Set<String> points = new LinkedHashSet<>();
        String meta = resource.getMetaJson();
        if (meta == null || meta.isBlank()) {
            return points;
        }
        try {
            JsonNode node = jsonUtils.read(meta, JsonNode.class);
            JsonNode list = node.isArray() ? node : node.path("knowledgePoints");
            if (list.isArray()) {
                list.forEach(item -> {
                    if (item.isTextual() && !item.asText().isBlank()) {
                        points.add(item.asText());
                    }
                });
            }
        } catch (Exception e) {
            log.debug("资源 metaJson 解析失败 resource={}: {}", resource.getId(), e.getMessage());
        }
        return points;
    }

    private void persist(Long studentId, List<Scored> top, String trigger) {
        if (top.isEmpty()) {
            return;
        }
        try {
            Instant before = Instant.now().minus(Duration.ofDays(Math.max(1, properties.getResultRetentionDays())));
            resultRepository.deleteOlderThan(studentId, before);
            List<RecommendationResultEntity> rows = new ArrayList<>(top.size());
            for (Scored item : top) {
                RecommendationResultEntity row = new RecommendationResultEntity();
                row.setStudentId(studentId);
                row.setResourceId(item.resource().getId());
                row.setTopic(item.resource().getTopic());
                row.setResourceType(item.resource().getType() == null ? null : item.resource().getType().name());
                row.setDifficulty(item.resource().getDifficulty());
                row.setScore(round3(item.score()));
                row.setReason(item.reason());
                row.setTriggerEvent(trigger.length() > 64 ? trigger.substring(0, 64) : trigger);
                row.setCreatedAt(Instant.now());
                rows.add(row);
            }
            resultRepository.saveAll(rows);
        } catch (Exception e) {
            // 明细表只是排查用，写失败不能影响推荐返回
            log.warn("推荐明细落库失败 student={}: {}", studentId, e.getMessage());
        }
    }

    private void cache(Long studentId, RecommendationResponse response) {
        try {
            stringRedisTemplate.opsForValue().set(CACHE_PREFIX + studentId,
                    jsonUtils.write(response), Duration.ofMinutes(Math.max(1, properties.getCacheMinutes())));
        } catch (Exception e) {
            log.warn("推荐结果缓存写入失败 student={}: {}", studentId, e.getMessage());
        }
    }

    private List<RecommendationResponse.InterestItem> toView(List<InterestItem> interests) {
        return interests.stream()
                .map(i -> new RecommendationResponse.InterestItem(i.kind(), i.name(), i.score()))
                .toList();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private double round3(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    private record Scored(ResourceEntity resource, double score, String reason) {
    }
}
