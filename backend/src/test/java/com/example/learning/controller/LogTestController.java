package com.example.learning.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.logging.aop.OperationLog;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 仅测试使用的控制器：验证 OperationLogAspect 对写请求的拦截与落库。
 */
@RestController
public class LogTestController {

    @PostMapping("/test/operation")
    @OperationLog(module = "测试模块", action = "测试动作")
    public ApiResult<Map<String, Object>> write(@RequestBody Map<String, Object> body) {
        return ApiResult.success(Map.of("echo", String.valueOf(body.get("name"))));
    }

    @PostMapping("/test/fail")
    public ApiResult<Void> fail() {
        throw new IllegalStateException("boom");
    }
}