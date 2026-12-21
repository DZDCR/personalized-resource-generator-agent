package com.example.learning.resource.dto.response;

import com.example.learning.resource.entity.ResourceEntity.ResourceType;

import java.time.Instant;

/**
 * 全文检索结果项。topicHighlight / snippet 已经过 HTML 转义，只含 &lt;em&gt; 标记，
 * 前端可直接按 HTML 渲染。
 */
public record ResourceSearchItem(
        Long id,
        ResourceType type,
        String topic,
        String topicHighlight,
        String snippet,
        String difficulty,
        Instant createdAt,
        double score
) {
}
