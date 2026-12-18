package com.example.learning.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.logging.aop.OperationLog;
import com.example.learning.dto.request.PathGenerateRequest;
import com.example.learning.service.PathService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 学习路径接口。
 */
@RestController
@RequestMapping("/api/path")
@RequiredArgsConstructor
public class PathController {

    private final PathService pathService;

    @PostMapping("/generate")
    @OperationLog(module = "学习路径", action = "生成学习路径")
    public ApiResult<Map<String, Object>> generate(@Valid @RequestBody PathGenerateRequest request) {
        return ApiResult.success(pathService.generate(
                Long.parseLong(request.studentId()), request.targetTopic()));
    }

    /** 当前进行中的路径（含节点与关联资源 id）。 */
    @GetMapping("/{studentId}")
    public ApiResult<Map<String, Object>> current(@PathVariable Long studentId) {
        return ApiResult.success(pathService.current(studentId));
    }

    /** 节点完成：标记 DONE 并解锁下一个节点。 */
    @PostMapping("/node/{nodeId}/done")
    @OperationLog(module = "学习路径", action = "完成学习节点")
    public ApiResult<Map<String, Object>> completeNode(@PathVariable Long nodeId,
                                                       @RequestParam Long studentId) {
        return ApiResult.success(pathService.completeNode(studentId, nodeId));
    }
}
