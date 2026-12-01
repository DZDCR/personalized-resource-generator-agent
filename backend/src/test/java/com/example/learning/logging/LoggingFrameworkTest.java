package com.example.learning.logging;

import com.example.learning.logging.core.FileAppender;
import com.example.learning.logging.core.LogConfig;
import com.example.learning.logging.core.LogEvent;
import com.example.learning.logging.core.LogLevel;
import com.example.learning.logging.core.LogManager;
import com.example.learning.logging.core.Logger;
import com.example.learning.logging.core.LoggerFactory;
import com.example.learning.logging.core.MemoryAppender;
import com.example.learning.logging.core.MessageFormatter;
import com.example.learning.logging.core.PatternLayout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自研日志框架的核心行为测试。
 *
 * <p>优先覆盖三类「写错了很难从现象反推」的逻辑：
 * 级别继承（决定日志会不会意外消失）、占位符渲染（决定日志内容是否正确）、
 * 环形缓冲淘汰（决定页面看到的是不是最新的日志）。
 */
class LoggingFrameworkTest {

    @AfterEach
    void tearDown() {
        // 单例状态会跨测试泄漏，每个用例结束还原
        LogManager.getDefault().shutdown();
    }

    // ------------------------------------------------------------------
    // 占位符
    // ------------------------------------------------------------------

    @Test
    @DisplayName("{} 按顺序替换，参数不足时保留占位符")
    void formatPlaceholders() {
        assertEquals("学生 S1 打开了 二叉树", MessageFormatter.format("学生 {} 打开了 {}", "S1", "二叉树"));
        assertEquals("x=1 {}", MessageFormatter.format("x={} {}", 1));
        assertEquals("null", MessageFormatter.format(null));
        assertEquals("没有参数", MessageFormatter.format("没有参数"));
    }

    @Test
    @DisplayName("\\{} 转义为字面量，不消耗参数")
    void formatEscapedPlaceholder() {
        assertEquals("字面量 {}", MessageFormatter.format("字面量 \\{}"));
        assertEquals("字面量 {} 真值 1", MessageFormatter.format("字面量 \\{} 真值 {}", 1));
    }

    // ------------------------------------------------------------------
    // 格式化
    // ------------------------------------------------------------------

    @Test
    @DisplayName("级别左对齐、logger 按最大长度缩略")
    void layoutWidthAndAbbreviation() {
        PatternLayout layout = new PatternLayout("%-5level|%logger{16}|%msg");
        LogEvent event = new LogEvent(
                0L, LogLevel.INFO,
                "com.example.learning.service.ResourceService",
                "main", null, "hi", null);

        assertEquals("INFO |.ResourceService|hi", layout.format(event));
    }

    @Test
    @DisplayName("模式串里的普通字符不受影响，含 % 的文本不会报错")
    void layoutLiteralPercent() {
        PatternLayout layout = new PatternLayout("%level: 进度 80% %msg");
        LogEvent event = new LogEvent(0L, LogLevel.WARN, "x", "main", null, "ok", null);

        assertEquals("WARN: 进度 80% ok", layout.format(event));
    }

    // ------------------------------------------------------------------
    // 级别继承
    // ------------------------------------------------------------------

    @Test
    @DisplayName("包名级别的配置对整棵子树生效")
    void levelInheritance() {
        LogManager manager = LogManager.getDefault();
        manager.configure(new LogConfig().setFileEnabled(false).setAsyncEnabled(false));

        manager.setLevel("com.example.learning.agent", LogLevel.DEBUG);

        assertEquals(LogLevel.DEBUG, manager.effectiveLevel("com.example.learning.agent.TutorAgent"));
        assertEquals(LogLevel.DEBUG, manager.effectiveLevel("com.example.learning.agent.product.QuizSet"));
        // 不在该子树下，回落根级别
        assertEquals(LogLevel.INFO, manager.effectiveLevel("com.example.learning.service.ResourceService"));
        // OFF 能彻底压掉一个包的所有日志
        manager.setLevel("com.example.learning.noisy", LogLevel.OFF);
        assertTrue(!manager.isEnabled("com.example.learning.noisy.Client", LogLevel.ERROR));
    }

    // ------------------------------------------------------------------
    // 端到端：Logger -> 级别过滤 -> 内存缓冲
    // ------------------------------------------------------------------

    @Test
    @DisplayName("级别不满足的日志不会进入缓冲，满足的能被原样读出")
    void loggerFiltersByLevelAndCaptureIntoMemory() {
        LogManager manager = LogManager.getDefault();
        manager.configure(new LogConfig()
                .setConsoleEnabled(false)
                .setFileEnabled(false)
                .setAsyncEnabled(false)
                .setRootLevel(LogLevel.INFO));

        Logger log = LoggerFactory.getLogger("com.example.learning.test.Demo");
        log.debug("这条 DEBUG 应当被丢弃");
        log.info("学生 {} 登录 {}", "S1", "now");

        MemoryAppender memory = manager.getMemoryAppender();
        assertNotNull(memory);
        List<MemoryAppender.StoredLog> logs = memory.snapshot();

        assertEquals(1, logs.size());
        assertEquals("学生 S1 登录 now", logs.get(0).event().message());
        assertEquals(LogLevel.INFO, logs.get(0).event().level());
    }

    @Test
    @DisplayName("最后一个参数是 Throwable 时，消息不串位且堆栈被保留")
    void throwableIsExtracted() {
        LogManager manager = LogManager.getDefault();
        manager.configure(new LogConfig()
                .setConsoleEnabled(false)
                .setFileEnabled(false)
                .setAsyncEnabled(false));

        Logger log = LoggerFactory.getLogger("com.example.learning.test.Demo");
        RuntimeException boom = new RuntimeException("炸了");
        log.error("处理失败 orderId={}", 42, boom);

        LogEvent event = manager.getMemoryAppender().snapshot().get(0).event();
        assertEquals("处理失败 orderId=42", event.message());
        assertEquals(boom, event.throwable());
    }

    // ------------------------------------------------------------------
    // 环形缓冲
    // ------------------------------------------------------------------

    @Test
    @DisplayName("容量满了之后淘汰最旧的一条，seq 保持单调递增")
    void memoryAppenderEvictsOldest() {
        MemoryAppender memory = new MemoryAppender(50);
        for (int i = 1; i <= 60; i++) {
            memory.append(event("m" + i));
        }

        assertEquals(50, memory.capacity());
        assertEquals(50, memory.size());
        assertEquals(10, memory.evicted());

        List<MemoryAppender.StoredLog> snapshot = memory.snapshot();
        assertEquals("m11", snapshot.get(0).event().message());
        assertEquals("m60", snapshot.get(49).event().message());
        assertEquals(11L, snapshot.get(0).seq());
        assertEquals(60L, snapshot.get(49).seq());
    }

    @Test
    @DisplayName("afterSeq 增量拉取只返回更新的部分")
    void memoryAppenderIncrementalSnapshot() {
        MemoryAppender memory = new MemoryAppender(50);
        for (int i = 1; i <= 5; i++) {
            memory.append(event("m" + i));
        }

        List<MemoryAppender.StoredLog> tail = memory.snapshotAfter(3L);
        assertEquals(2, tail.size());
        assertEquals("m4", tail.get(0).event().message());
        assertEquals(5L, memory.lastSeq());
    }

    // ------------------------------------------------------------------
    // 文件输出
    // ------------------------------------------------------------------

    @Test
    @DisplayName("文件输出端按天命名并写入完整内容")
    void fileAppenderWritesToDisk(@TempDir Path tempDir) throws IOException {
        FileAppender appender = new FileAppender(
                tempDir, "app", new PatternLayout("%level %msg%n"),
                1024 * 1024, 7);

        appender.append(event("第一条"));
        appender.append(event("第二条"));
        appender.flush();
        appender.close();

        try (Stream<Path> files = Files.list(tempDir)) {
            Path logFile = files.findFirst().orElseThrow();
            assertTrue(logFile.getFileName().toString().startsWith("app-"),
                    "文件名应按天生成：" + logFile);
            String content = Files.readString(logFile);
            assertTrue(content.contains("INFO 第一条"), "内容缺失：" + content);
            assertTrue(content.contains("INFO 第二条"), "内容缺失：" + content);
        }
    }

    private static LogEvent event(String message) {
        return new LogEvent(System.currentTimeMillis(), LogLevel.INFO, "com.example.demo", "main", null, message, null);
    }
}
