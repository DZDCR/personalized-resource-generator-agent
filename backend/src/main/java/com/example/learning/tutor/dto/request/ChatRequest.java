package com.example.learning.tutor.dto.request;

import jakarta.validation.constraints.NotBlank;

/**
 * 对话请求：统一入口（画像构建 / 辅导问答，由后端路由）。
 */
public record ChatRequest(
        @NotBlank(message = "studentId 不能为空") String studentId,
        @NotBlank(message = "message 不能为空") String message,
        String mode
) {
    public ChatRequest {
        // 默认走自由对话；传 PROFILE 可切换到画像构建模式
        if (mode == null || mode.isBlank()) {
            mode = "CHAT";
        }
    }
}