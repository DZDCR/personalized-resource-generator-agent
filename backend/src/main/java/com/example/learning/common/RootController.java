package com.example.learning.common;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 根路径说明页。
 *
 * <p>存在的理由很朴素：8080 是纯 API 端口，但人习惯性地会直接在浏览器里打开它。
 * 如果没有这个映射，看到的是 404（修好之前甚至是 500 的"服务器内部错误"），
 * 第一反应就是"后端挂了"。
 *
 * <p>返回一份自我说明，把该访问的地址直接写出来，能省掉一整轮排查。
 */
@RestController
public class RootController {

    @GetMapping("/")
    public ApiResult<Map<String, Object>> index() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("service", "learning-agent-system");
        info.put("status", "UP");
        info.put("message", "这是后端 API 服务，页面请访问前端");
        info.put("frontend", "http://localhost:5173");
        info.put("logConsole", "http://localhost:5173/logs");
        info.put("health", "/api/ops/health");
        return ApiResult.success(info);
    }
}
