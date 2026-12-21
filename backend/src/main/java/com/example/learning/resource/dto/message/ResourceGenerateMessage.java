package com.example.learning.resource.dto.message;

import com.example.learning.resource.dto.request.ResourceGenerateRequest;

import java.util.List;
import java.util.Map;

/**
 * 资源生成队列消息。
 *
 * <p>消息只携带"做什么"，不携带大对象；
 * retryCount 随重试递增，用于判断何时进入死信队列。
 */
public record ResourceGenerateMessage(
        String taskId,
        String studentId,
        String topic,
        List<String> resourceTypes,
        Map<String, String> constraints,
        int retryCount,
        long createdAt
) {

    public ResourceGenerateMessage nextRetry() {
        return new ResourceGenerateMessage(
                taskId, studentId, topic, resourceTypes, constraints, retryCount + 1, createdAt);
    }

    public ResourceGenerateRequest toRequest() {
        return new ResourceGenerateRequest(studentId, topic, resourceTypes, constraints);
    }
}
