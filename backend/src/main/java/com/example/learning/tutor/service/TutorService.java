package com.example.learning.tutor.service;

import com.example.learning.logging.core.LogText;
import com.example.learning.recommend.LearningEvent;
import com.example.learning.recommend.LearningEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 辅导服务骨架：多模态答疑组装（加分项）。
 * 生产实现：问题分类 → TutorAgent 生成 → 文字+图解+代码差异&视频片段拼接。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TutorService {

    private final LearningEventPublisher eventPublisher;

    public Map<String, Object> answer(Long studentId, String question) {
        String type = classify(question);
        // 记录问题原文的摘要：答疑日志的价值就在于「学生到底问了什么」
        log.info("答疑请求 studentId={} 类型={} 问题=\"{}\"", studentId, type, LogText.brief(question));

        // 提问本身就是学习行为：投递给推荐链路（主题由消费端按资源主题匹配补齐）
        eventPublisher.publish(LearningEvent.tutorQuestion(studentId, question));

        // 不能用 Map.of：它不接受 null 值，visualBlock 为 null 时会直接抛 NPE，
        // 表现为答疑接口 500 —— 这类"看起来是业务错、其实是集合 API 约束"的坑要写清楚
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("type", type);
        reply.put("text", "骨架阶段占位解答，" + question);
        reply.put("visualBlock", null);
        return reply;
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