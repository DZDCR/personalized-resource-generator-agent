package com.example.learning.logging;

import com.example.learning.logging.core.LogConfig;
import com.example.learning.logging.core.LogLevel;
import com.example.learning.logging.core.PatternLayout;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 自研日志框架配置。前缀 app.logging，对应 application.yml。
 *
 * <p>这一层只做「Spring 配置 → 框架配置」的翻译，框架本身（logging.core）不认识 Spring，
 * 因此可以脱离容器单独测试。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.logging")
public class LoggingProperties {

    /** 总开关：关掉后框架不接管任何输出，回落到 Spring Boot 默认的 logback。 */
    private boolean enabled = true;

    /** 全局最低级别（DEBUG/INFO/WARN/ERROR/OFF）。 */
    private String level = "INFO";

    /** 按包名或类名精细覆盖级别，例如 com.example.learning.agent: DEBUG。 */
    private Map<String, String> levels = new LinkedHashMap<>();

    private Console console = new Console();
    private File file = new File();
    private Memory memory = new Memory();
    private Async async = new Async();
    private Capture capture = new Capture();

    @Data
    public static class Console {
        private boolean enabled = true;
        /** ANSI 颜色。Windows 老终端不识别，默认关闭。 */
        private boolean color = false;
        private String pattern = PatternLayout.DEFAULT_PATTERN;
    }

    @Data
    public static class File {
        private boolean enabled = true;
        /** 日志目录，默认项目内 data/logs，避免落到系统临时目录。 */
        private String dir = "./data/logs";
        private String name = "app";
        private long maxFileSizeMb = 10;
        private int maxHistoryDays = 7;
        private String pattern = PatternLayout.FILE_PATTERN;
    }

    @Data
    public static class Memory {
        private boolean enabled = true;
        /** 环形缓冲容量：只影响页面能回看多少条，不占常驻增长的堆。 */
        private int capacity = 2000;
    }

    @Data
    public static class Async {
        private boolean enabled = true;
        /** 异步队列容量。满了就丢，绝不阻塞业务线程。 */
        private int queueCapacity = 8192;
    }

    @Data
    public static class Capture {
        /** 是否把现有 logback 日志（@Slf4j、Spring 内部、第三方库）也捕获到页面。 */
        private boolean enabled = true;
        /** 捕获阈值：低于该级别的 logback 日志不进入内存缓冲。 */
        private String level = "INFO";
    }

    /**
     * 翻译成框架配置对象。
     */
    public LogConfig toLogConfig() {
        LogConfig config = new LogConfig()
                .setRootLevel(LogLevel.parse(level, LogLevel.INFO))
                .setConsoleEnabled(console.isEnabled())
                .setConsoleColor(console.isColor())
                .setConsolePattern(console.getPattern())
                .setFileEnabled(file.isEnabled())
                .setFileDir(Path.of(file.getDir()))
                .setFileBaseName(file.getName())
                .setFileMaxSizeBytes(Math.max(0, file.getMaxFileSizeMb()) * 1024 * 1024)
                .setFileMaxHistoryDays(file.getMaxHistoryDays())
                .setFilePattern(file.getPattern())
                .setMemoryEnabled(memory.isEnabled())
                .setMemoryCapacity(memory.getCapacity())
                .setAsyncEnabled(async.isEnabled())
                .setAsyncQueueCapacity(async.getQueueCapacity());

        Map<String, LogLevel> parsed = new LinkedHashMap<>();
        levels.forEach((name, raw) -> {
            LogLevel parsedLevel = LogLevel.parse(raw, null);
            if (name != null && !name.isBlank() && parsedLevel != null) {
                parsed.put(name.trim(), parsedLevel);
            }
        });
        config.setLevels(parsed);
        return config;
    }

    public LogLevel captureLevel() {
        return LogLevel.parse(capture.getLevel(), LogLevel.INFO);
    }
}
