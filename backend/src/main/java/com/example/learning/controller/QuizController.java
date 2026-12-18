package com.example.learning.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.logging.aop.OperationLog;
import com.example.learning.common.BizException;
import com.example.learning.common.JsonUtils;
import com.example.learning.dto.request.QuizSubmitRequest;
import com.example.learning.entity.QuizRecordEntity;
import com.example.learning.entity.ResourceEntity;
import com.example.learning.recommend.LearningEvent;
import com.example.learning.recommend.LearningEventPublisher;
import com.example.learning.repository.QuizRecordRepository;
import com.example.learning.service.ProfileService;
import com.example.learning.service.QuizGradingService;
import com.example.learning.service.QuizGradingService.GradingResult;
import com.example.learning.service.ResourceService;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 练习测试接口：真判分 → 写 quiz_records → 回写画像 → 投递学习事件。
 */
@Slf4j
@RestController
@RequestMapping("/api/quiz")
@RequiredArgsConstructor
public class QuizController {

    private final QuizGradingService gradingService;
    private final QuizRecordRepository quizRecordRepository;
    private final ResourceService resourceService;
    private final ProfileService profileService;
    private final JsonUtils jsonUtils;
    private final LearningEventPublisher eventPublisher;

    @PostMapping("/submit")
    @OperationLog(module = "测验", action = "提交测验答案")
    public ApiResult<Map<String, Object>> submit(@RequestBody QuizSubmitRequest request) {
        Long studentId = parseStudentId(request.studentId());
        if (studentId == null) {
            throw new BizException(400, "studentId 必须是数字");
        }
        ResourceEntity resource = resourceService.get(request.resourceId());
        if (resource.getType() != ResourceEntity.ResourceType.QUIZ) {
            throw new BizException(400, "该资源不是练习题库");
        }

        GradingResult grading = gradingService.grade(resource, request.answers());
        QuizRecordEntity record = new QuizRecordEntity();
        record.setStudentId(studentId);
        record.setResourceId(resource.getId());
        record.setTopic(resource.getTopic());
        record.setScore(grading.score());
        record.setDurationSec(request.durationSec());
        record.setAnswersJson(jsonUtils.write(grading.items()));
        record.setCreatedAt(Instant.now());
        quizRecordRepository.save(record);

        profileService.recordQuizOutcome(studentId, resource.getTopic(), grading.score(),
                weakPoints(resource, grading));

        publishQuizEvent(request);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("score", grading.score());
        result.put("correctCount", grading.correctCount());
        result.put("total", grading.total());
        result.put("message", grading.message());
        result.put("items", grading.items());
        result.put("recordId", record.getId());
        log.info("练习判分 student={} resource={} 得分={} 正确={}/{}",
                studentId, resource.getId(), grading.score(), grading.correctCount(), grading.total());
        return ApiResult.success(result);
    }

    private List<String> weakPoints(ResourceEntity resource, GradingResult grading) {
        if (grading.score() >= 80) {
            return List.of();
        }
        List<String> points = new ArrayList<>();
        if (resource.getMetaJson() != null && !resource.getMetaJson().isBlank()) {
            try {
                JsonNode node = jsonUtils.read(resource.getMetaJson(), JsonNode.class);
                JsonNode list = node.isArray() ? node : node.path("knowledgePoints");
                if (list.isArray()) {
                    list.forEach(item -> points.add(item.asText()));
                }
            } catch (Exception e) {
                log.debug("知识点解析失败 resource={}: {}", resource.getId(), e.getMessage());
            }
        }
        if (points.isEmpty() && resource.getTopic() != null) {
            points.add(resource.getTopic());
        }
        return points;
    }

    private void publishQuizEvent(QuizSubmitRequest request) {
        Long studentId = parseStudentId(request.studentId());
        if (studentId == null) {
            log.warn("练习提交的 studentId 不是数字，跳过事件投递: {}", request.studentId());
            return;
        }
        int answerCount = request.answers() == null ? 0 : request.answers().size();
        eventPublisher.publish(LearningEvent.quizSubmit(studentId, request.resourceId(), answerCount,
                request.durationSec()));
    }

    private Long parseStudentId(String studentId) {
        try {
            return studentId == null ? null : Long.parseLong(studentId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
