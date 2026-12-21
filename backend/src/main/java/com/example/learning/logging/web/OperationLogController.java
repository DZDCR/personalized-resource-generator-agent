package com.example.learning.logging.web;

import com.example.learning.common.ApiResult;
import com.example.learning.logging.entity.SysOperationLog;
import com.example.learning.logging.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 持久化操作日志查询接口（数据来自 AOP 切面写入的 sys_operation_log 表）。
 *
 * <p>与 /api/logs 的分工：/api/logs 是运行期实时日志（内存环形缓冲 + SSE），
 * 这里是可以跨重启、分页检索的操作审计记录。
 */
@RestController
@RequestMapping("/api/operation-logs")
@RequiredArgsConstructor
public class OperationLogController {

    private final OperationLogService operationLogService;

    @GetMapping
    public ApiResult<OperationLogService.PageResult<SysOperationLog>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String module,
            @RequestParam(required = false) Boolean success,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResult.success(operationLogService.search(keyword, username, module, success, page, size));
    }
}
