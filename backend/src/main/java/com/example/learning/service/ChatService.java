package com.example.learning.service;

<<<<<<< HEAD
import com.example.learning.agent.ChatAgent;
import com.example.learning.agent.ProfileAgent;
import com.example.learning.agent.ProfileAgent.ProfileUpdate;
import com.example.learning.agent.TutorAgent;
import com.example.learning.agent.TutorAgent.TutorAnswer;
=======
import com.example.learning.logging.core.LogText;
>>>>>>> feat/logging-framework
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 对话服务。
 * <p>默认模式（CHAT）：像 DeepSeek / Claude 一样进行多轮自由对话，
 * 每个学生维护一份服务端会话历史，每轮把完整历史发给模型。
 * <p>PROFILE 模式：保留原有的画像构建 → 辅导路由，用于画像演示。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    private static final double CONFIDENCE_THRESHOLD = 0.8;
    private static final int MAX_HISTORY_MESSAGES = 20;

    private final ProfileService profileService;
    private final ProfileAgent profileAgent;
    private final TutorAgent tutorAgent;
    private final ChatAgent chatAgent;

    /** 每个学生的多轮对话历史（内存版，重启后清空） */
    private final Map<Long, List<Message>> chatHistories = new ConcurrentHashMap<>();

    public Map<String, Object> handleDialogue(Long studentId, String message, String mode) {
        String profileJson = profileService.getProfileJson(studentId);
<<<<<<< HEAD
        boolean profileMature = !"{}".equals(profileJson);
        // 操作日志记下消息摘要，便于事后还原「学生问了什么、走到了哪条分支」
        log.info("对话请求 studentId={} 模式={} 消息=\"{}\"",
                studentId, profileMature ? "TUTORING" : "PROFILE_BUILDING", LogText.brief(message));

        if (!profileMature) {
            // TODO: 调用 ProfileAgent.extract，应用画像更新，返回 replyToStudent
=======

        if ("PROFILE".equalsIgnoreCase(mode)) {
            if (!profileService.isProfileComplete(studentId)) {
                return buildProfile(studentId, profileJson, message);
            }
            return tutor(profileJson, message);
        }
        return freeChat(studentId, profileJson, message);
    }

    // ---------- 自由对话 ----------

    private Map<String, Object> freeChat(Long studentId, String profileJson, String message) {
        List<Message> history = chatHistories.computeIfAbsent(
                studentId, id -> Collections.synchronizedList(new ArrayList<>()));

        synchronized (history) {
            history.add(new UserMessage(message));

            Optional<String> reply = chatAgent.chat(profileJson, history);
            if (reply.isEmpty() || reply.get().isBlank()) {
                history.remove(history.size() - 1);
                log.warn("free chat failed for student {}", studentId);
                return Map.of(
                        "mode", "CHAT",
                        "reply", "抱歉，这次没能生成回复，请稍后再试。"
                );
            }

            history.add(new AssistantMessage(reply.get()));
            trimHistory(history);
            return Map.of("mode", "CHAT", "reply", reply.get());
        }
    }

    private void trimHistory(List<Message> history) {
        while (history.size() > MAX_HISTORY_MESSAGES) {
            history.remove(0);
            if (!history.isEmpty()) {
                history.remove(0);
            }
        }
    }

    // ---------- 画像构建（PROFILE 模式） ----------

    private Map<String, Object> buildProfile(Long studentId, String profileJson, String message) {
        Optional<ProfileUpdate> extracted = profileAgent.extract(profileJson, message);
        if (extracted.isEmpty()) {
            log.warn("profile extraction failed for student {}", studentId);
>>>>>>> big-screen
            return Map.of(
                    "mode", "PROFILE_BUILDING",
                    "reply", "我暂时没理解你的回答，可以再具体说说你的专业、年级或学习目标吗？"
            );
        }

        ProfileUpdate update = extracted.get();
        if (update.updatePath() != null && !update.updatePath().isBlank() && update.updateValue() != null) {
            profileService.applyUpdate(studentId, update.updatePath(), update.updateValue());
        }
        if (update.confidenceDelta() != null) {
            profileService.addConfidence(studentId, update.confidenceDelta());
        }

        if (update.dialogueDone() || profileService.getConfidence(studentId) >= CONFIDENCE_THRESHOLD) {
            profileService.markProfileComplete(studentId);
            log.info("profile completed for student {}", studentId);
        }

        String reply = update.replyToStudent();
        if (reply == null || reply.isBlank()) {
            reply = "好的，我记下了。你平时每周大概能投入多少时间学习？";
        }
        return Map.of("mode", "PROFILE_BUILDING", "reply", reply);
    }

    private Map<String, Object> tutor(String profileJson, String message) {
        String type = classify(message);
        Optional<TutorAnswer> answerOpt = tutorAgent.explain(message, profileJson, type);
        if (answerOpt.isEmpty()) {
            log.warn("tutor answer failed, type={}", type);
            return Map.of(
                    "mode", "TUTORING",
                    "reply", "抱歉，这次没能生成解答，请稍后再试。"
            );
        }

        TutorAnswer answer = answerOpt.get();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", "TUTORING");
        result.put("reply", answer.text() == null ? "" : answer.text());
        result.put("type", type);
        result.put("visualBlock", answer.visualBlock());
        result.put("socraticHint", answer.socraticHint());
        result.put("relatedTopics", answer.relatedTopics() == null ? List.of() : answer.relatedTopics());
        return result;
    }

    private String classify(String question) {
        if (question.contains("报错") || question.contains("代码") || question.contains("编译")) {
            return "code";
        }
        if (question.contains("怎么算") || question.contains("推导") || question.contains("为什么等于")) {
            return "calculation";
        }
        return "concept";
    }
}
