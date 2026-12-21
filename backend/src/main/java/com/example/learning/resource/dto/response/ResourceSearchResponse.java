package com.example.learning.resource.dto.response;

import java.util.List;

/**
 * 全文检索响应：nextCursor 为空表示已经是最后一页。
 */
public record ResourceSearchResponse(
        List<ResourceSearchItem> items,
        long total,
        String nextCursor,
        String didYouMean,
        long tookMs,
        int pageSize
) {
}
