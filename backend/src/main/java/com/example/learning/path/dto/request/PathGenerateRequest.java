package com.example.learning.path.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;



/**
 * 学习路径生成请求体：学生画像 → AI 多智能体 → 个性化路径节点序列。
 */
public record PathGenerateRequest(
        @NotBlank String studentId,
        @NotBlank String targetTopic
) {}