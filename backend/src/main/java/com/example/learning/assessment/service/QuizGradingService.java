package com.example.learning.assessment.service;

import com.example.learning.agent.product.QuizSet;
import com.example.learning.common.JsonUtils;
import com.example.learning.resource.entity.ResourceEntity;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 练习判分：选择题本地比对答案，简答题调用一次模型批量判分。
 *
 * <p>选择题不走模型：答案就在资源 JSON 里，本地比对更稳定、可解释。
 * 简答题合并成一次模型调用，避免每道题都打一次 LLM 把接口拖慢。
 */
@Slf4j
@Service
public class QuizGradingService {

    private final ChatClient chatClient;
    private final JsonUtils jsonUtils;

    public QuizGradingService(ChatClient.Builder chatClientBuilder, JsonUtils jsonUtils) {
        this.chatClient = chatClientBuilder.build();
        this.jsonUtils = jsonUtils;
    }

    public GradingResult grade(ResourceEntity resource, List<String> answers) {
        List<QuizSet.QuizItem> items = parseItems(resource);
        if (items.isEmpty()) {
            return new GradingResult(0, 0, 0, List.of(), "资源题目为空，无法判分");
        }
        List<String> safeAnswers = answers == null ? List.of() : answers;
        List<ItemResult> results = new ArrayList<>(items.size());

        List<Map<String, Object>> shortAnswerTasks = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            QuizSet.QuizItem item = items.get(i);
            String answer = i < safeAnswers.size() && safeAnswers.get(i) != null ? safeAnswers.get(i).trim() : "";
            if (isChoice(item)) {
                boolean correct = matchesChoice(answer, item.answer(), item.options());
                results.add(new ItemResult(i, item.id(), item.question(), answer, item.answer(),
                        correct, item.explanation(), correct ? "选择正确" : "选项不匹配"));
            } else {
                results.add(new ItemResult(i, item.id(), item.question(), answer, item.answer(),
                        false, item.explanation(), "待模型判分"));
                shortAnswerTasks.add(new LinkedHashMap<>(Map.of(
                        "index", i,
                        "question", item.question() == null ? "" : item.question(),
                        "reference", item.answer() == null ? "" : item.answer(),
                        "student", answer)));
            }
        }

        if (!shortAnswerTasks.isEmpty()) {
            applyModelGrading(results, shortAnswerTasks);
        }

        long correctCount = results.stream().filter(ItemResult::correct).count();
        double score = round(results.isEmpty() ? 0 : correctCount * 100.0 / results.size());
        String message = correctCount == results.size()
                ? "全部答对，继续保持"
                : "答对 " + correctCount + "/" + results.size() + " 题，错题已记入薄弱点";
        return new GradingResult(score, (int) correctCount, results.size(), results, message);
    }

    private List<QuizSet.QuizItem> parseItems(ResourceEntity resource) {
        if (resource == null || resource.getContentJson() == null) {
            return List.of();
        }
        try {
            QuizSet set = jsonUtils.read(resource.getContentJson(), QuizSet.class);
            return set == null || set.items() == null ? List.of() : set.items();
        } catch (Exception e) {
            log.warn("题库 JSON 解析失败 resource={}: {}", resource.getId(), e.getMessage());
            return List.of();
        }
    }

    private boolean isChoice(QuizSet.QuizItem item) {
        return item.options() != null && !item.options().isEmpty();
    }

    /** 答案可能是字母、选项文本或带前缀的选项文本，统一转成选项文本后比对。 */
    private boolean matchesChoice(String studentAnswer, String expected, List<String> options) {
        String student = normalize(studentAnswer);
        String reference = normalize(expected);
        if (student.isEmpty() || reference.isEmpty()) {
            return false;
        }
        Integer studentIndex = letterIndex(student, options.size());
        Integer referenceIndex = letterIndex(reference, options.size());
        if (studentIndex != null && studentIndex < options.size()) {
            student = normalize(options.get(studentIndex));
        }
        if (referenceIndex != null && referenceIndex < options.size()) {
            reference = normalize(options.get(referenceIndex));
        }
        return student.equals(reference);
    }

    /** 识别 A/B/C/D 以及 "A." "选项A" 这类写法，返回 0 基下标。 */
    private Integer letterIndex(String value, int optionCount) {
        String cleaned = value.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        if (cleaned.isEmpty() || cleaned.length() > 2) {
            return null;
        }
        char first = cleaned.charAt(0);
        if (first >= 'A' && first < 'A' + optionCount) {
            return first - 'A';
        }
        if (cleaned.length() == 1 && Character.isDigit(first)) {
            int index = first - '1';
            return index >= 0 && index < optionCount ? index : null;
        }
        return null;
    }

    private void applyModelGrading(List<ItemResult> results, List<Map<String, Object>> tasks) {
        String prompt = buildGradingPrompt(tasks);
        try {
            String content = chatClient.prompt().user(prompt).call().content();
            Map<Integer, Judge> judges = parseJudges(content);
            for (int i = 0; i < results.size(); i++) {
                Judge judge = judges.get(i);
                if (judge != null) {
                    ItemResult old = results.get(i);
                    results.set(i, new ItemResult(old.index(), old.id(), old.question(), old.studentAnswer(),
                            old.expected(), judge.correct(), old.explanation(), judge.reason()));
                }
            }
        } catch (Exception e) {
            log.warn("简答题模型判分失败，降级为关键词匹配: {}", e.getMessage());
            for (int i = 0; i < results.size(); i++) {
                ItemResult old = results.get(i);
                if (!"待模型判分".equals(old.judge())) {
                    continue;
                }
                boolean correct = keywordMatch(old.studentAnswer(), old.expected());
                results.set(i, new ItemResult(old.index(), old.id(), old.question(), old.studentAnswer(),
                        old.expected(), correct, old.explanation(), "模型不可用，按关键词匹配"));
            }
        }
    }

    private String buildGradingPrompt(List<Map<String, Object>> tasks) {
        String payload = jsonUtils.write(tasks);
        return """
                你是严格但公平的判卷老师。下面是一组简答题、参考答案与学生作答（JSON 数组）。
                请逐题判断学生作答是否表达了参考答案的核心含义（不要求措辞完全一致）。
                只输出 JSON，不要任何解释文字，格式：
                {"results":[{"index":0,"correct":true,"reason":"判分理由（30字内）"}]}

                题目：
                """ + payload;
    }

    private Map<Integer, Judge> parseJudges(String content) {
        Map<Integer, Judge> judges = new LinkedHashMap<>();
        if (content == null || content.isBlank()) {
            return judges;
        }
        String json = stripFence(content);
        try {
            JsonNode root = jsonUtils.read(json, JsonNode.class);
            JsonNode list = root.isArray() ? root : root.path("results");
            for (JsonNode node : list) {
                int index = node.path("index").asInt(-1);
                if (index < 0) {
                    continue;
                }
                judges.put(index, new Judge(node.path("correct").asBoolean(false),
                        node.path("reason").asText("模型判分")));
            }
        } catch (Exception e) {
            log.warn("判分结果 JSON 解析失败: {}", e.getMessage());
        }
        return judges;
    }

    private String stripFence(String content) {
        String json = content.trim();
        int fence = json.indexOf("```");
        if (fence >= 0) {
            int start = json.indexOf('\n', fence);
            int end = json.indexOf("```", fence + 3);
            if (start >= 0 && end > start) {
                json = json.substring(start + 1, end).trim();
            }
        }
        int arrayStart = json.indexOf('[');
        int objectStart = json.indexOf('{');
        int start = arrayStart >= 0 && (objectStart < 0 || arrayStart < objectStart) ? arrayStart : objectStart;
        if (start > 0) {
            json = json.substring(start);
        }
        return json;
    }

    /** 模型不可用时的兜底：参考答案的关键词至少命中一半。 */
    private boolean keywordMatch(String studentAnswer, String reference) {
        if (reference == null || reference.isBlank()) {
            return false;
        }
        String student = normalize(studentAnswer);
        if (student.isEmpty()) {
            return false;
        }
        String[] keywords = reference.split("[\\s,，。；;、]+");
        int total = 0;
        int hit = 0;
        for (String keyword : keywords) {
            String word = normalize(keyword);
            if (word.length() < 2) {
                continue;
            }
            total++;
            if (student.contains(word)) {
                hit++;
            }
        }
        return total > 0 && hit * 2 >= total;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim()
                .replaceAll("^[A-Da-d][.、:：)]\\s*", "")
                .replaceAll("\\s+", "")
                .toLowerCase(Locale.ROOT);
    }

    private double round(double value) {
        return Math.round(value * 100) / 100.0;
    }

    private record Judge(boolean correct, String reason) {
    }

    public record ItemResult(
            int index,
            String id,
            String question,
            String studentAnswer,
            String expected,
            boolean correct,
            String explanation,
            String judge) {
    }

    public record GradingResult(
            double score,
            int correctCount,
            int total,
            List<ItemResult> items,
            String message) {
    }
}
