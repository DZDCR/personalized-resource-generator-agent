package com.example.learning.search;

import com.example.learning.resource.entity.ResourceEntity.ResourceType;

import java.time.Instant;

/**
 * 进入倒排索引的文档快照，与数据库实体解耦，便于单测直接构造。
 */
public record SearchDocument(
        long id,
        ResourceType type,
        String topic,
        String difficulty,
        Long studentId,
        Instant createdAt,
        String contentText
) {
}
