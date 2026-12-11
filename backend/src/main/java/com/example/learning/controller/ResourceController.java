package com.example.learning.controller;

import com.example.learning.agent.Orchestrator;
import com.example.learning.common.ApiResult;
import com.example.learning.dto.request.ResourceGenerateRequest;
import com.example.learning.dto.response.GenerateTaskResponse;
import com.example.learning.dto.response.ResourceSearchResponse;
import com.example.learning.dto.response.ResourceSuggestion;
import com.example.learning.dto.response.ResourceSummary;
import com.example.learning.entity.ResourceEntity;
import com.example.learning.search.ResourceSearchService;
import com.example.learning.service.ResourceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 资源接口：多智能体生成 + 查询。
 */
@RestController
@RequestMapping("/api/resources")
@RequiredArgsConstructor
public class ResourceController {

    private final Orchestrator orchestrator;
    private final ResourceService resourceService;
    private final ResourceSearchService resourceSearchService;

    /** 提交多智能体生成任务（异步），立即返回任务号。 */
    @PostMapping("/generate")
    public ApiResult<GenerateTaskResponse> generate(@Valid @RequestBody ResourceGenerateRequest request) {
        return ApiResult.success(orchestrator.start(request));
    }

    @GetMapping("/{studentId}")
    public ApiResult<List<ResourceSummary>> list(@PathVariable Long studentId) {
        return ApiResult.success(resourceService.listByStudent(studentId));
    }

    @GetMapping("/detail/{id}")
    public ApiResult<ResourceEntity> detail(@PathVariable Long id) {
        return ApiResult.success(resourceService.get(id));
    }

    /**
     * 全文检索：筛选、排序、游标分页都在索引侧完成。
     * cursor 为空表示第一页；返回值 nextCursor 为空表示没有下一页。
     */
    @GetMapping("/search")
    public ApiResult<ResourceSearchResponse> search(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, name = "q") String q,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String difficulty,
            @RequestParam(defaultValue = "relevance") String sort,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) Long studentId) {
        String effectiveKeyword = keyword != null && !keyword.isBlank() ? keyword : q;
        return ApiResult.success(resourceSearchService.search(
                effectiveKeyword, type, difficulty, sort, cursor, size, studentId));
    }

    /** 搜索框下拉联想。prefix 与 q 等价，方便快捷调用。 */
    @GetMapping("/suggest")
    public ApiResult<List<ResourceSuggestion>> suggest(
            @RequestParam(required = false) String prefix,
            @RequestParam(required = false, name = "q") String q,
            @RequestParam(defaultValue = "8") int limit) {
        String effectivePrefix = prefix != null && !prefix.isBlank() ? prefix : q;
        return ApiResult.success(resourceSearchService.suggest(
                effectivePrefix == null ? "" : effectivePrefix, limit));
    }
}