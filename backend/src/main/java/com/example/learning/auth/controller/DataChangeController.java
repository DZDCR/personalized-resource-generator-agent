package com.example.learning.auth.controller;

import com.example.learning.auth.entity.DataChangeLog;
import com.example.learning.auth.service.DataChangeLogService;
import com.example.learning.common.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 数据变更日志与按日志恢复接口。
 */
@RestController
@RequestMapping("/api/data-changes")
@RequiredArgsConstructor
public class DataChangeController {

    private final DataChangeLogService dataChangeLogService;

    @GetMapping
    public ApiResult<DataChangeLogService.PageResult<DataChangeLog>> list(
            @RequestParam(required = false) String tableName,
            @RequestParam(required = false) String rowId,
            @RequestParam(required = false) Boolean restored,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResult.success(dataChangeLogService.search(tableName, rowId, restored, page, size));
    }

    @PostMapping("/{id}/restore")
    public ApiResult<DataChangeLogService.RestoreResult> restore(@PathVariable Long id,
                                                                 Authentication authentication) {
        String operator = authentication == null ? "system" : authentication.getName();
        return ApiResult.success(dataChangeLogService.restore(id, operator));
    }
}
