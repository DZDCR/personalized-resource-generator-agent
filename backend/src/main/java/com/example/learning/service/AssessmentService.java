package com.example.learning.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 学习效果评估服务骨架（加分项）。
 * 生产实现：聚合测试得分/学习行为 → LLM 生成定性报告 →
 * 回写画像 + 触发路径动态调整。
 */
@Slf4j
@Service
public class AssessmentService {

    public Map<String, Object> weeklyReport(Long studentId) {
        log.info("生成周报 studentId={}", studentId);
        Map<String, Object> report = Map.of(
                "studentId", studentId,
                "period", "2026-W37",
                "scoreTotal", 0,
                "dimensions", Map.of("knowledge", 0, "effort", 0, "efficiency", 0, "growth", 0),
                "report", "骨架阶段：接入 quiz_records + learning_events 后生成"
        );
        log.debug("周报内容已生成 studentId={} 周期={}", studentId, report.get("period"));
        return report;
    }
}