package com.example.learning.logging.web;

import com.example.learning.common.ApiResult;
import com.example.learning.logging.core.LogLevel;
import com.example.learning.logging.core.LogManager;
import com.example.learning.logging.core.Logger;
import com.example.learning.logging.core.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 日志框架演示接口。
 *
 * <p>这个 Controller 存在的意义是把「框架能力」变成可以点的按钮：
 * 各级别输出、占位符、异常堆栈、traceId 串联、级别继承、批量压力，
 * 点一下就能在页面上看到对应效果，而不只是读文档。
 *
 * <p>注意这里用的是自研 {@link Logger}，不是 Lombok 的 {@code @Slf4j} ——
 * 两种日志最终会汇入同一个页面，这本身也是演示的一部分。
 */
@RestController
@RequestMapping("/api/logs/demo")
public class DemoLogController {

    private static final Logger log = LoggerFactory.getLogger(DemoLogController.class);

    /**
     * 演示专用 logger，在 application.yml 里单独配成 DEBUG。
     *
     * <p>为什么不用 {@link #log}：演示按钮的意义是「选什么级别就能看到什么级别」，
     * 如果用本类的 logger，它会继承 web 包的 INFO 阈值，选 DEBUG 时日志被静默丢弃，
     * 用户只会觉得按钮坏了。
     */
    private static final Logger DEMO = LoggerFactory.getLogger("com.example.learning.demo");

    /**
     * 模拟多智能体系统的几个角色，用于展示「按 logger 名分来源」。
     *
     * <p>名字统一加 {@code demo.} 前缀：真实编排器 {@code Orchestrator} 的 logger 名也是
     * {@code com.example.learning.agent.Orchestrator}，如果演示数据用同名，
     * 页面上就分不清「这条是我刚操作产生的」还是「演示按钮造的假数据」。
     * 现在只要看短名是不是以 {@code demo.} 开头即可。
     */
    private static final Logger ORCHESTRATOR = LoggerFactory.getLogger("com.example.learning.demo.Orchestrator");
    private static final Logger PLANNER = LoggerFactory.getLogger("com.example.learning.demo.PlannerAgent");
    private static final Logger WRITER = LoggerFactory.getLogger("com.example.learning.demo.DocWriterAgent");
    private static final Logger RETRIEVER = LoggerFactory.getLogger("com.example.learning.demo.VectorRetriever");

    /**
     * 打一条指定级别的日志，验证占位符与级别过滤。
     */
    @PostMapping
    public ApiResult<Map<String, Object>> write(@RequestBody(required = false) DemoLogRequest request) {
        LogLevel level = LogLevel.parse(request == null ? null : request.level(), LogLevel.INFO);
        String message = request == null || request.message() == null || request.message().isBlank()
                ? "这是一条演示日志 {} / {}"
                : request.message();

        DEMO.log(level, message, "占位符1", LocalTime.now().withNano(0));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("level", level.name());
        result.put("message", message);
        result.put("currentLevel", LogManager.getDefault().effectiveLevel(DemoLogController.class.getName()).name());
        return ApiResult.success(result);
    }

    /**
     * 模拟一次完整的资源生成链路：一条请求打散在多个 logger、多个级别上，
     * 但共享同一个 traceId —— 这正是页面上「按 traceId 串联」想展示的效果。
     */
    @PostMapping("/scenario")
    public ApiResult<List<String>> scenario() {
        List<String> steps = new ArrayList<>();

        ORCHESTRATOR.info("收到资源生成请求 studentId={} topic={} types={}", "S1001", "二叉树遍历", "[DOC, QUIZ, MINDMAP]");
        steps.add("orchestrator 接收请求");

        PLANNER.debug("画像加载完成：掌握度={} 偏好={}，拆解知识点 {} 个", 0.42, "图解型", 12);
        steps.add("planner 拆解知识点");

        long begin = System.currentTimeMillis();
        RETRIEVER.info("向量检索开始 collection={} topK={}", "learning_resources", 8);
        sleep(60);
        double hitRate = 0.32;
        if (hitRate < 0.5) {
            // 降级路径：这类日志最有价值，平时不出现，出问题时全靠它还原当时的选择
            RETRIEVER.warn("检索命中率偏低 hitRate={} 阈值={}，降级为关键词检索", hitRate, 0.5);
            steps.add("retriever 降级");
        }
        RETRIEVER.info("检索完成 耗时={}ms 命中={} 条", System.currentTimeMillis() - begin, 5);
        steps.add("retriever 完成检索");

        WRITER.info("生成文档：章节数={} 预计字数={}", 5, 1800);
        WRITER.debug("首个章节预览={}", "二叉树的定义与基本性质……");
        steps.add("writer 生成文档");

        // 业务异常在本地捕获并记录：不往外抛，因为这条链路是可降级的
        try {
            throw new IllegalStateException("QuizAgent 返回的 JSON 缺少 answer 字段");
        } catch (RuntimeException ex) {
            ORCHESTRATOR.error("试题生成失败，已跳过该类型 topic={} 已完成={}/3", "二叉树遍历", 2, ex);
            steps.add("orchestrator 记录异常");
        }

        ORCHESTRATOR.info("资源生成结束 成功={} 失败={} 总耗时={}ms", 2, 1, System.currentTimeMillis() - begin);
        steps.add("orchestrator 收尾");
        return ApiResult.success(steps);
    }

    /**
     * 故意抛出未被捕获的异常，验证「异常 → 全局异常处理器 → 500 响应 → 日志」的完整闭环。
     */
    @PostMapping("/exception")
    public ApiResult<Void> exception() {
        log.warn("即将抛出演示异常，用于验证堆栈捕获");
        throw new IllegalStateException("演示异常：这是一条用于验证日志框架捕获堆栈的错误");
    }

    /**
     * 批量写日志，用于观察环形缓冲的淘汰与异步队列的表现。
     * 前端在统计面板上能看到 totalAppended / evicted 的增长。
     */
    @PostMapping("/burst")
    public ApiResult<Map<String, Object>> burst(@RequestParam(defaultValue = "100") int count) {
        int safeCount = Math.max(1, Math.min(count, 5000));
        for (int i = 1; i <= safeCount; i++) {
            if (i % 10 == 0) {
                log.warn("批量演示第 {}/{} 条：每 10 条一条 WARN，便于观察级别分布", i, safeCount);
            } else {
                log.info("批量演示第 {}/{} 条：异步入队，不阻塞调用线程", i, safeCount);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("written", safeCount);
        result.put("stats", LogManager.getDefault().stats());
        return ApiResult.success(result);
    }

    /**
     * 展示级别继承：改一个包名就能影响整棵子树，
     * 返回的 effectiveLevels 直接把这个规则摊开给使用者看。
     */
    @GetMapping("/levels")
    public ApiResult<Map<String, Object>> levels() {
        LogManager manager = LogManager.getDefault();
        Map<String, String> effective = new LinkedHashMap<>();
        for (String name : List.of(
                "com.example.learning.agent.Orchestrator",
                "com.example.learning.agent.PlannerAgent",
                "com.example.learning.retrieval.VectorRetriever",
                "com.example.learning.service.ResourceService",
                "com.example.learning.web.Http")) {
            effective.put(name, manager.effectiveLevel(name).name());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("root", manager.effectiveLevel("").name());
        result.put("effectiveLevels", effective);
        result.put("stats", manager.stats());
        return ApiResult.success(result);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * @param level   DEBUG/INFO/WARN/ERROR，缺省 INFO
     * @param message 支持 {} 占位符
     */
    public record DemoLogRequest(String level, String message) {
    }
}
