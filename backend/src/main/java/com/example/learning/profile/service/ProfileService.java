package com.example.learning.profile.service;

import com.example.learning.common.JsonUtils;
import com.example.learning.profile.entity.StudentProfileEntity;
import com.example.learning.profile.repository.StudentProfileRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

/**
 * 画像服务：对话式画像构建 + 随学随新。
 *
 * <p>存储：{@code student_profiles} 每次更新追加一行（version +1），
 * 读取取版本最大的一行。这样既能回看画像演化，又不会丢掉历史置信度。
 *
 * <p>合并规则：数值字段按「历史 0.6 + 新增 0.4」加权，避免单次回答把画像带偏；
 * 字符串/列表按点路径直接写入（列表取并集），不做整体覆盖。
 * 画像只按点路径更新，绝不把整个 JSON 重写为模型输出。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfileService {

    private static final double HISTORY_WEIGHT = 0.6;
    private static final double NEW_WEIGHT = 0.4;
    private static final double CONFIDENCE_THRESHOLD = 0.8;

    private final StudentProfileRepository profileRepository;
    private final JsonUtils jsonUtils;

    // ------------------------------------------------------------------
    // 读取
    // ------------------------------------------------------------------

    /** 供 Agent 使用的画像 JSON；没有画像时返回空对象，绝不编造维度。 */
    public String getProfileJson(Long studentId) {
        if (studentId == null) {
            return "{}";
        }
        return latest(studentId).map(StudentProfileEntity::getProfileJson).orElse("{}");
    }

    /** 供 /api/profile 返回：解析后的画像对象（含 meta.version / meta.confidence）。 */
    public JsonNode getProfile(Long studentId) {
        ObjectNode root = readRoot(studentId);
        Optional<StudentProfileEntity> entity = latest(studentId);
        if (entity.isEmpty()) {
            // 没有画像就返回空对象，不凭空补难度档
            return root;
        }
        ObjectNode meta = ensureMeta(root);
        meta.put("version", entity.get().getVersion() == null ? 0 : entity.get().getVersion());
        meta.put("confidence", entity.get().getConfidence() == null ? 0 : entity.get().getConfidence());
        if (!meta.has("difficulty_level")) {
            meta.put("difficulty_level", inferDifficulty(root));
        }
        return root;
    }

    public double getConfidence(Long studentId) {
        Optional<StudentProfileEntity> entity = latest(studentId);
        if (entity.isPresent() && entity.get().getConfidence() != null) {
            return entity.get().getConfidence();
        }
        JsonNode confidence = readRoot(studentId).path("meta").path("confidence");
        return confidence.isNumber() ? confidence.asDouble() : 0.0;
    }

    public int getVersion(Long studentId) {
        return latest(studentId).map(StudentProfileEntity::getVersion).orElse(0);
    }

    public boolean isProfileComplete(Long studentId) {
        return readRoot(studentId).path("meta").path("profile_complete").asBoolean(false);
    }

    // ------------------------------------------------------------------
    // 对话抽取写入
    // ------------------------------------------------------------------

    /**
     * 记录一次画像抽取结果。
     *
     * @param updatePath  点路径，如 dimensions.cognitive_style.primary
     * @param updateValue 新值
     */
    @Transactional
    public synchronized void applyUpdate(Long studentId, String updatePath, Object updateValue) {
        if (studentId == null || updatePath == null || updatePath.isBlank()) {
            return;
        }
        ObjectNode root = readRoot(studentId);
        mergeAtPath(root, updatePath, updateValue);
        saveVersion(studentId, root, getConfidence(studentId));
        log.info("画像更新 student={} 路径={} 新版本={}", studentId, updatePath, getVersion(studentId));
    }

    @Transactional
    public synchronized void addConfidence(Long studentId, double delta) {
        double next = Math.min(1.0, Math.max(0.0, getConfidence(studentId) + delta));
        ObjectNode root = readRoot(studentId);
        ensureMeta(root).put("confidence", round(next, 3));
        saveVersion(studentId, root, next);
    }

    @Transactional
    public synchronized void markProfileComplete(Long studentId) {
        ObjectNode root = readRoot(studentId);
        ensureMeta(root).put("profile_complete", true);
        saveVersion(studentId, root, getConfidence(studentId));
        log.info("画像标记完成 student={} version={}", studentId, getVersion(studentId));
    }

    // ------------------------------------------------------------------
    // 随学随新：资源完成 / 练习结果 / 评估
    // ------------------------------------------------------------------

    /** 资源完成：记录学习行为与曝光度；完成本身不等于掌握，掌握度只由练习分数驱动。 */
    @Transactional
    public synchronized void recordResourceCompletion(Long studentId, String topic, Integer knowledgePointCount) {
        if (studentId == null) {
            return;
        }
        ObjectNode root = readRoot(studentId);
        ObjectNode knowledge = ensureObject(ensureObject(root, "dimensions"), "knowledge_base");
        double exposure = knowledge.path("exposure").asDouble(0.0);
        knowledge.put("exposure", round(Math.min(1.0, exposure + 0.1), 3));

        ObjectNode behaviors = ensureObject(root, "behaviors");
        behaviors.put("resource_complete_count", behaviors.path("resource_complete_count").asInt(0) + 1);
        if (knowledgePointCount != null) {
            behaviors.put("last_knowledge_point_count", knowledgePointCount);
        }
        appendUnique(ensureArray(behaviors, "recent_topics"), topic, 10);
        ensureMeta(root).put("last_activity_at", Instant.now().toString());
        saveVersion(studentId, root, getConfidence(studentId));
    }

    /**
     * 练习结果：掌握度加权更新 + 薄弱点累计 + 难度档位升降。
     *
     * @param score     本次得分 0~100
     * @param weakPoints 错题涉及的知识点
     */
    @Transactional
    public synchronized void recordQuizOutcome(Long studentId, String topic, double score,
                                               java.util.List<String> weakPoints) {
        if (studentId == null) {
            return;
        }
        ObjectNode root = readRoot(studentId);
        ObjectNode knowledge = ensureObject(ensureObject(root, "dimensions"), "knowledge_base");

        double previous = knowledge.path("mastery").asDouble(0.5);
        double incoming = Math.max(0, Math.min(1, score / 100.0));
        double mastery = previous * HISTORY_WEIGHT + incoming * NEW_WEIGHT;
        knowledge.put("mastery", round(mastery, 4));
        knowledge.put("last_quiz_score", round(score, 2));
        knowledge.put("mastery_updated_at", Instant.now().toString());
        appendUnique(ensureArray(knowledge, "weak_points"), topic == null ? null : topic, 10);

        ObjectNode errorPreferences = ensureObject(ensureObject(root, "dimensions"), "error_preferences");
        ArrayNode frequent = ensureArray(errorPreferences, "high_frequency");
        if (weakPoints != null) {
            for (String point : weakPoints) {
                appendUnique(frequent, point, 10);
            }
        }

        ObjectNode behaviors = ensureObject(root, "behaviors");
        behaviors.put("quiz_count", behaviors.path("quiz_count").asInt(0) + 1);
        behaviors.put("last_quiz_score", round(score, 2));

        ObjectNode meta = ensureMeta(root);
        meta.put("difficulty_level", nextDifficulty(meta.path("difficulty_level").asText(inferDifficulty(root)), score));
        meta.put("last_activity_at", Instant.now().toString());
        saveVersion(studentId, root, getConfidence(studentId));
        log.info("练习结果已回写画像 student={} 得分={} 掌握度={} 难度档={}",
                studentId, round(score, 2), round(mastery, 3), meta.path("difficulty_level").asText());
    }

    /** 评估回写：掌握度加权更新，并按趋势调整难度档位。 */
    @Transactional
    public synchronized void recordAssessment(Long studentId, double knowledgeScore, double trend) {
        if (studentId == null) {
            return;
        }
        ObjectNode root = readRoot(studentId);
        ObjectNode knowledge = ensureObject(ensureObject(root, "dimensions"), "knowledge_base");
        double previous = knowledge.path("mastery").asDouble(0.5);
        double incoming = Math.max(0, Math.min(1, knowledgeScore / 100.0));
        double mastery = previous * HISTORY_WEIGHT + incoming * NEW_WEIGHT;
        knowledge.put("mastery", round(mastery, 4));
        knowledge.put("assessment_trend", round(trend, 3));

        ObjectNode meta = ensureMeta(root);
        String current = meta.path("difficulty_level").asText(inferDifficulty(root));
        String next = current;
        if (knowledgeScore >= 85 && trend >= 0) {
            next = harder(current);
        } else if (knowledgeScore < 60) {
            next = easier(current);
        }
        meta.put("difficulty_level", next);
        meta.put("last_assessment_at", Instant.now().toString());
        saveVersion(studentId, root, getConfidence(studentId));
        log.info("评估回写画像 student={} 知识得分={} 掌握度={} 难度档 {}->{}",
                studentId, round(knowledgeScore, 2), round(mastery, 3), current, next);
    }

    public String getDifficultyLevel(Long studentId) {
        JsonNode meta = readRoot(studentId).path("meta");
        return meta.path("difficulty_level").asText("easy");
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private Optional<StudentProfileEntity> latest(Long studentId) {
        if (studentId == null) {
            return Optional.empty();
        }
        return profileRepository.findTopByStudentIdOrderByVersionDesc(studentId);
    }

    private ObjectNode readRoot(Long studentId) {
        String json = getProfileJson(studentId);
        try {
            JsonNode node = jsonUtils.read(json, JsonNode.class);
            if (node instanceof ObjectNode objectNode) {
                return objectNode;
            }
        } catch (Exception e) {
            log.warn("画像 JSON 非法，按空画像处理 student={}", studentId);
        }
        return jsonUtils.read("{}", ObjectNode.class);
    }

    /** 每次更新追加一行：version 单调递增，历史行保留。 */
    private void saveVersion(Long studentId, ObjectNode root, double confidence) {
        int nextVersion = getVersion(studentId) + 1;
        ObjectNode meta = ensureMeta(root);
        meta.put("version", nextVersion);
        meta.put("confidence", round(confidence, 3));

        StudentProfileEntity entity = new StudentProfileEntity();
        entity.setStudentId(studentId);
        entity.setProfileJson(jsonUtils.write(root));
        entity.setVersion(nextVersion);
        entity.setConfidence(round(confidence, 3));
        profileRepository.save(entity);
    }

    /**
     * 按点路径写入：数值字段加权，列表取并集，其余直接覆盖该字段。
     * 中间节点缺失时自动创建。
     */
    private void mergeAtPath(ObjectNode root, String path, Object value) {
        String[] parts = path.split("\\.");
        ObjectNode current = root;
        for (int i = 0; i < parts.length - 1; i++) {
            JsonNode child = current.get(parts[i]);
            current = child instanceof ObjectNode existing ? existing : current.putObject(parts[i]);
        }
        String field = parts[parts.length - 1];
        JsonNode existing = current.get(field);
        JsonNode incoming = normalizeIncoming(jsonUtils.toNode(value));
        if (existing != null && existing.isNumber() && incoming != null && incoming.isNumber()) {
            double merged = existing.asDouble() * HISTORY_WEIGHT + incoming.asDouble() * NEW_WEIGHT;
            current.put(field, round(merged, 4));
            return;
        }
        if (existing != null && existing.isArray() && incoming != null && incoming.isArray()) {
            ArrayNode merged = (ArrayNode) existing;
            java.util.List<String> values = new java.util.ArrayList<>();
            incoming.forEach(item -> values.add(item.asText()));
            values.forEach(item -> appendUnique(merged, item, 20));
            return;
        }
        current.set(field, incoming);
    }

    /**
     * 模型偶尔把对象值转义成字符串（"{\"major\":...}"）。这里尝试还原为对象/数组，
     * 否则画像里会出现「维度是一段 JSON 字符串」的脏结构。
     */
    private JsonNode normalizeIncoming(JsonNode incoming) {
        if (incoming == null || !incoming.isTextual()) {
            return incoming;
        }
        String text = incoming.asText().trim();
        boolean looksLikeObject = text.startsWith("{") && text.endsWith("}");
        boolean looksLikeArray = text.startsWith("[") && text.endsWith("]");
        if (!looksLikeObject && !looksLikeArray) {
            return incoming;
        }
        try {
            return jsonUtils.read(text, JsonNode.class);
        } catch (Exception e) {
            return incoming;
        }
    }

    private ObjectNode ensureMeta(ObjectNode root) {
        JsonNode meta = root.get("meta");
        return meta instanceof ObjectNode objectMeta ? objectMeta : root.putObject("meta");
    }

    private ObjectNode ensureObject(ObjectNode parent, String field) {
        JsonNode child = parent.get(field);
        return child instanceof ObjectNode objectNode ? objectNode : parent.putObject(field);
    }

    private ArrayNode ensureArray(ObjectNode parent, String field) {
        JsonNode child = parent.get(field);
        return child instanceof ArrayNode arrayNode ? arrayNode : parent.putArray(field);
    }

    private void appendUnique(ArrayNode array, String value, int max) {
        if (value == null || value.isBlank()) {
            return;
        }
        for (JsonNode item : array) {
            if (value.equals(item.asText())) {
                return;
            }
        }
        array.add(value);
        while (array.size() > max) {
            array.remove(0);
        }
    }

    private String inferDifficulty(ObjectNode root) {
        double mastery = root.path("dimensions").path("knowledge_base").path("mastery").asDouble(0.5);
        if (mastery >= 0.8) {
            return "hard";
        }
        return mastery >= 0.55 ? "medium" : "easy";
    }

    private String nextDifficulty(String current, double score) {
        if (score >= 85) {
            return harder(current);
        }
        if (score < 60) {
            return easier(current);
        }
        return current;
    }

    private String harder(String level) {
        return switch (level == null ? "" : level.toLowerCase(Locale.ROOT)) {
            case "easy" -> "medium";
            case "medium" -> "hard";
            default -> "hard";
        };
    }

    private String easier(String level) {
        return switch (level == null ? "" : level.toLowerCase(Locale.ROOT)) {
            case "hard" -> "medium";
            case "medium" -> "easy";
            default -> "easy";
        };
    }

    private double round(double value, int scale) {
        double factor = Math.pow(10, scale);
        return Math.round(value * factor) / factor;
    }
}
