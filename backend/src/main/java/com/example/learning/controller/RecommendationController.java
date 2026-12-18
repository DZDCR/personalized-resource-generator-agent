package com.example.learning.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.logging.aop.OperationLog;
import com.example.learning.dto.response.RecommendationResponse;
import com.example.learning.recommend.RecommendationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

/**
 * 实时推荐接口。
 *
 * <p>约定：无论 Kafka/Redis 是否可用，这里都返回 200 + degraded 标志，
 * 由前端决定提示文案。推荐是增值功能，不能因为依赖不在就把页面打成 500。
 */
@Slf4j
@RestController
@RequestMapping("/api/recommendations")
@RequiredArgsConstructor
public class RecommendationController {

    private final RecommendationService recommendationService;

    @GetMapping("/{studentId}")
    public ApiResult<RecommendationResponse> get(@PathVariable Long studentId,
                                                 @RequestParam(defaultValue = "0") int limit) {
        return ApiResult.success(safeGet(studentId, limit));
    }

    /**
     * 推荐卡片负反馈：标记「不感兴趣」后 7 天内不再召回该资源，并立即返回重算结果。
     * 载荷：{"resourceId": 123, "reason": "not_interested"}
     */
    @PostMapping("/{studentId}/feedback")
    @OperationLog(module = "推荐", action = "提交推荐反馈")
    public ApiResult<RecommendationResponse> feedback(@PathVariable Long studentId,
                                                      @RequestBody java.util.Map<String, Object> body) {
        Long resourceId = parseLong(body == null ? null : body.get("resourceId"));
        if (resourceId == null) {
            return ApiResult.success(degraded(studentId, "缺少 resourceId，未记录负反馈"));
        }
        return ApiResult.success(recommendationService.markNotInterested(studentId, resourceId));
    }

    private Long parseLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return value == null ? null : Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 跳过缓存、立刻按当前兴趣窗口重算（排查与演示用）。 */
    @PostMapping("/{studentId}/refresh")
    @OperationLog(module = "推荐", action = "刷新推荐")
    public ApiResult<RecommendationResponse> refresh(@PathVariable Long studentId,
                                                     @RequestParam(defaultValue = "0") int limit) {
        return ApiResult.success(safeRefresh(studentId, limit));
    }

    private RecommendationResponse safeGet(Long studentId, int limit) {
        try {
            return recommendationService.get(studentId, limit);
        } catch (Exception e) {
            log.warn("推荐查询失败 student={}: {}", studentId, e.getMessage());
            return degraded(studentId, "推荐服务暂时不可用：" + e.getMessage());
        }
    }

    private RecommendationResponse safeRefresh(Long studentId, int limit) {
        try {
            return recommendationService.recompute(studentId, "api-refresh").limitedTo(limit);
        } catch (Exception e) {
            log.warn("推荐重算失败 student={}: {}", studentId, e.getMessage());
            return degraded(studentId, "推荐重算失败：" + e.getMessage());
        }
    }

    private RecommendationResponse degraded(Long studentId, String message) {
        return new RecommendationResponse(studentId, System.currentTimeMillis(), true, false,
                "empty", message, java.util.List.of(), java.util.List.of());
    }
}
