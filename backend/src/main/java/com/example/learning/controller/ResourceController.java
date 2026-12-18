package com.example.learning.controller;

import com.example.learning.agent.Orchestrator;
import com.example.learning.common.ApiResult;
import com.example.learning.logging.aop.OperationLog;
import com.example.learning.dto.request.ResourceGenerateRequest;
import com.example.learning.dto.response.GenerateTaskResponse;
import com.example.learning.dto.response.ResourceSearchResponse;
import com.example.learning.dto.response.ResourceSuggestion;
import com.example.learning.dto.response.ResourceSummary;
import com.example.learning.dto.response.TaskStatusResponse;
import com.example.learning.entity.ResourceEntity;
import com.example.learning.search.ResourceSearchService;
import com.example.learning.service.ResourceService;
import com.example.learning.service.ResourceTaskProducer;
import com.example.learning.service.TaskStatusService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 资源接口：多智能体生成 + 查询。
 */
@RestController
@RequestMapping("/api/resources")
@RequiredArgsConstructor
public class ResourceController {

    private final Orchestrator orchestrator;
    private final ResourceService resourceService;
    private final ResourceTaskProducer taskProducer;
    private final TaskStatusService taskStatusService;
    private final ResourceSearchService resourceSearchService;

    /**
     * 提交生成任务：走 RabbitMQ 队列（生产推荐路径）。
     * 接口只做入队，立即返回 taskId，前端通过 WebSocket 获取进度。
     */
    @PostMapping("/generate")
    @OperationLog(module = "资源管理", action = "提交资源生成任务")
    public ApiResult<GenerateTaskResponse> generate(@Valid @RequestBody ResourceGenerateRequest request) {
        return ApiResult.success(taskProducer.submit(request));
    }

    /** 查询任务状态（Redis），可用于轮询兜底。 */
    @GetMapping("/task/{taskId}")
    public ApiResult<TaskStatusResponse> taskStatus(@PathVariable String taskId) {
        return ApiResult.success(taskStatusService.get(taskId));
    }

    /** 直接异步执行（不经队列），用于对比或队列不可用时降级。 */
    @PostMapping("/generate-direct")
    @OperationLog(module = "资源管理", action = "直接生成资源")
    public ApiResult<GenerateTaskResponse> generateDirect(@Valid @RequestBody ResourceGenerateRequest request) {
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

    /** 待审核资源列表（需要 resource:review 权限）。 */
    @GetMapping("/review/pending")
    @PreAuthorize("hasAuthority('resource:review')")
    public ApiResult<List<ResourceEntity>> pendingReview() {
        return ApiResult.success(resourceService.pendingReview());
    }

    /** 审核：{"approved":true,"comment":"..."}；通过后状态为 APPROVED，等待发布。 */
    @PostMapping("/{id}/review")
    @PreAuthorize("hasAuthority('resource:review')")
    @OperationLog(module = "资源管理", action = "审核资源")
    public ApiResult<ResourceEntity> review(@PathVariable Long id,
                                            @RequestBody(required = false) Map<String, Object> body,
                                            Authentication authentication) {
        boolean approved = body != null && Boolean.TRUE.equals(body.get("approved"));
        String comment = body == null || body.get("comment") == null ? "" : String.valueOf(body.get("comment"));
        return ApiResult.success(resourceService.review(id, approved, comment, actor(authentication)));
    }

    /** 发布：审核通过后进入推荐池（需要 resource:publish 权限）。 */
    @PostMapping("/{id}/publish")
    @PreAuthorize("hasAuthority('resource:publish')")
    @OperationLog(module = "资源管理", action = "发布资源")
    public ApiResult<ResourceEntity> publish(@PathVariable Long id, Authentication authentication) {
        return ApiResult.success(resourceService.publish(id, actor(authentication)));
    }

    private String actor(Authentication authentication) {
        return authentication == null ? "anonymous" : authentication.getName();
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