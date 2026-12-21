package com.example.learning.assessment.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;



/**
 * 测验提交请求体：学生一次性提交答案，后端据此批改并落 QuizRecordEntity。
 */
public record QuizSubmitRequest(
        @NotBlank String studentId,
        @NotNull Long resourceId,
        @NotNull java.util.List<String> answers,
        Integer durationSec
) {}