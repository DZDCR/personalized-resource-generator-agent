package com.example.learning.recommend;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 学习行为事件（Kafka learning.event 的消息体）。
 *
 * <p>字段刻意扁平：主题、知识点、难度、资源类型都能直接参与兴趣加权，
 * 消费端不必再回头解析一堆嵌套 JSON。
 *
 * @param eventId       事件唯一 id，便于在 Kafka 与明细表之间对照
 * @param studentId     学生 id，同时作为消息 key（按学生分区，保证顺序）
 * @param eventType     事件类型：resource_open / resource_complete / quiz_submit / tutor_question ...
 * @param topic         学习主题
 * @param knowledgePoints 知识点列表
 * @param difficulty    难度：easy / medium / hard
 * @param resourceType  资源类型：DOC / QUIZ / MINDMAP ...
 * @param resourceId    关联资源 id（埋点里带了就透传，消费端再回表补齐）
 * @param text          原始文本（如答疑问题、搜索词），用于补充兴趣信号
 * @param occurredAt    事件发生时间
 */
public record LearningEvent(
        String eventId,
        Long studentId,
        String eventType,
        String topic,
        List<String> knowledgePoints,
        String difficulty,
        String resourceType,
        Long resourceId,
        String text,
        Instant occurredAt
) {

    /**
     * 由埋点接口的 payload 构造事件。
     *
     * <p>payload 是前端自由结构，这里只认几个约定字段；
     * 认不出来就保持为空，绝不臆测一个主题去污染兴趣窗口。
     */
    public static LearningEvent fromTelemetry(Long studentId, String eventType, Object payload) {
        Map<?, ?> map = payload instanceof Map<?, ?> value ? value : Map.of();
        String topic = text(map.get("topic"));
        List<String> points = stringList(map.get("knowledgePoints"));
        String resourceType = firstNonNull(text(map.get("resourceType")), text(map.get("type")));
        String content = firstNonNull(text(map.get("text")), text(map.get("question")));
        return new LearningEvent(
                UUID.randomUUID().toString(),
                studentId,
                eventType,
                topic,
                points,
                text(map.get("difficulty")),
                resourceType,
                number(map.get("resourceId")),
                content,
                Instant.now());
    }

    /** 辅导提问：题目文本可能包含某个主题，具体主题由消费端回表匹配。 */
    public static LearningEvent tutorQuestion(Long studentId, String question) {
        return new LearningEvent(UUID.randomUUID().toString(), studentId, "tutor_question",
                null, List.of(), null, null, null, question, Instant.now());
    }

    /** 练习提交：只知道资源 id 与作答情况，主题由消费端回表补齐。 */
    public static LearningEvent quizSubmit(Long studentId, Long resourceId, int answerCount, Integer durationSec) {
        String text = durationSec == null
                ? "作答 " + answerCount + " 题"
                : "作答 " + answerCount + " 题，用时 " + durationSec + " 秒";
        return new LearningEvent(UUID.randomUUID().toString(), studentId, "quiz_submit",
                null, List.of(), null, null, resourceId, text, Instant.now());
    }

    /** 用资源表里的真实标签补齐主题/难度/类型，缺什么补什么。 */
    public LearningEvent enriched(String realTopic, String realDifficulty, String realType) {
        return new LearningEvent(
                eventId,
                studentId,
                eventType,
                topic != null ? topic : realTopic,
                knowledgePoints,
                difficulty != null ? difficulty : realDifficulty,
                resourceType != null ? resourceType : realType,
                resourceId,
                text,
                occurredAt);
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String result = String.valueOf(value).trim();
        return result.isEmpty() ? null : result;
    }

    private static Long number(Object value) {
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

    private static String firstNonNull(String first, String second) {
        return first != null ? first : second;
    }

    private static List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            List<String> result = new ArrayList<>(list.size());
            for (Object item : list) {
                String text = text(item);
                if (text != null) {
                    result.add(text);
                }
            }
            return result;
        }
        String single = text(value);
        return single == null ? List.of() : List.of(single);
    }
}
