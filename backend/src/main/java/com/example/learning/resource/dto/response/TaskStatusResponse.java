package com.example.learning.resource.dto.response;

/**
 * 任务状态查询响应（状态存放在 Redis，跨实例可见）。
 */
public record TaskStatusResponse(
        String taskId,
        String status,
        long updatedAt,
        String error
) {
}
