package com.example.learning.logging.core;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 框架自己的配置对象（纯 POJO，不依赖 Spring）。
 *
 * <p>刻意不让 core 包直接读 Spring 的 {@code @ConfigurationProperties}：
 * 日志框架要能在单元测试、main 方法、甚至非 Spring 环境里跑起来。
 * 外部配置由 integration 层翻译成本对象再交给 {@link LogManager#configure(LogConfig)}。
 */
public final class LogConfig {

    /** 全局最低级别。 */
    private LogLevel rootLevel = LogLevel.INFO;

    // ---- 控制台 ----
    private boolean consoleEnabled = true;
    private boolean consoleColor = false;
    private String consolePattern = PatternLayout.DEFAULT_PATTERN;

    // ---- 文件 ----
    private boolean fileEnabled = true;
    private Path fileDir = Path.of("data", "logs");
    private String fileBaseName = "app";
    private long fileMaxSizeBytes = 10L * 1024 * 1024;
    private int fileMaxHistoryDays = 7;
    private String filePattern = PatternLayout.FILE_PATTERN;

    // ---- 内存缓冲（供页面查看） ----
    private boolean memoryEnabled = true;
    private int memoryCapacity = 2000;

    // ---- 异步 ----
    private boolean asyncEnabled = true;
    private int asyncQueueCapacity = 8192;

    /** 按包名/类名覆盖级别，例如 {@code com.example.learning.agent -> DEBUG}。 */
    private Map<String, LogLevel> levels = new LinkedHashMap<>();

    public LogLevel getRootLevel() {
        return rootLevel;
    }

    public LogConfig setRootLevel(LogLevel rootLevel) {
        this.rootLevel = rootLevel;
        return this;
    }

    public boolean isConsoleEnabled() {
        return consoleEnabled;
    }

    public LogConfig setConsoleEnabled(boolean consoleEnabled) {
        this.consoleEnabled = consoleEnabled;
        return this;
    }

    public boolean isConsoleColor() {
        return consoleColor;
    }

    public LogConfig setConsoleColor(boolean consoleColor) {
        this.consoleColor = consoleColor;
        return this;
    }

    public String getConsolePattern() {
        return consolePattern;
    }

    public LogConfig setConsolePattern(String consolePattern) {
        this.consolePattern = consolePattern;
        return this;
    }

    public boolean isFileEnabled() {
        return fileEnabled;
    }

    public LogConfig setFileEnabled(boolean fileEnabled) {
        this.fileEnabled = fileEnabled;
        return this;
    }

    public Path getFileDir() {
        return fileDir;
    }

    public LogConfig setFileDir(Path fileDir) {
        this.fileDir = fileDir;
        return this;
    }

    public String getFileBaseName() {
        return fileBaseName;
    }

    public LogConfig setFileBaseName(String fileBaseName) {
        this.fileBaseName = fileBaseName;
        return this;
    }

    public long getFileMaxSizeBytes() {
        return fileMaxSizeBytes;
    }

    public LogConfig setFileMaxSizeBytes(long fileMaxSizeBytes) {
        this.fileMaxSizeBytes = fileMaxSizeBytes;
        return this;
    }

    public int getFileMaxHistoryDays() {
        return fileMaxHistoryDays;
    }

    public LogConfig setFileMaxHistoryDays(int fileMaxHistoryDays) {
        this.fileMaxHistoryDays = fileMaxHistoryDays;
        return this;
    }

    public String getFilePattern() {
        return filePattern;
    }

    public LogConfig setFilePattern(String filePattern) {
        this.filePattern = filePattern;
        return this;
    }

    public boolean isMemoryEnabled() {
        return memoryEnabled;
    }

    public LogConfig setMemoryEnabled(boolean memoryEnabled) {
        this.memoryEnabled = memoryEnabled;
        return this;
    }

    public int getMemoryCapacity() {
        return memoryCapacity;
    }

    public LogConfig setMemoryCapacity(int memoryCapacity) {
        this.memoryCapacity = memoryCapacity;
        return this;
    }

    public boolean isAsyncEnabled() {
        return asyncEnabled;
    }

    public LogConfig setAsyncEnabled(boolean asyncEnabled) {
        this.asyncEnabled = asyncEnabled;
        return this;
    }

    public int getAsyncQueueCapacity() {
        return asyncQueueCapacity;
    }

    public LogConfig setAsyncQueueCapacity(int asyncQueueCapacity) {
        this.asyncQueueCapacity = asyncQueueCapacity;
        return this;
    }

    public Map<String, LogLevel> getLevels() {
        return levels;
    }

    public LogConfig setLevels(Map<String, LogLevel> levels) {
        this.levels = levels == null ? new LinkedHashMap<>() : new LinkedHashMap<>(levels);
        return this;
    }
}
