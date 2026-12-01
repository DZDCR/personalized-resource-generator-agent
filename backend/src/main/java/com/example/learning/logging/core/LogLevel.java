package com.example.learning.logging.core;

/**
 * 日志级别。
 *
 * <p>权重是递增的整数，判定规则只有一条：事件的权重 >= 阈值的权重才输出。
 * 这样「级别继承」和「全局阈值」可以复用同一套比较逻辑，不必为每个级别写 if。
 *
 * <p>{@link #OFF} 的权重取 {@link Integer#MAX_VALUE}，意味着任何事件都无法通过它，
 * 用于彻底关掉某个包名的日志（比在代码里删日志语句更可控）。
 *
 * <p>刻意没有提供 TRACE：项目里没有任何一处需要比 DEBUG 更细的粒度，
 * 保留一个永远用不到的级别只会让人在配置时多犹豫一次。
 */
public enum LogLevel {

    DEBUG(10),
    INFO(20),
    WARN(30),
    ERROR(40),
    OFF(Integer.MAX_VALUE);

    private final int weight;

    LogLevel(int weight) {
        this.weight = weight;
    }

    public int weight() {
        return weight;
    }

    /**
     * 以本级别为阈值时，是否允许输出 {@code eventLevel} 级别的事件。
     */
    public boolean allows(LogLevel eventLevel) {
        return eventLevel.weight >= this.weight;
    }

    /**
     * 宽松解析：兼容大小写、前后空格和常见别名（WARNING/FATAL），
     * 无法识别时回落，避免因为写错一个字母就让应用起不来。
     */
    public static LogLevel parse(String raw, LogLevel fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String normalized = raw.trim().toUpperCase(java.util.Locale.ROOT);
        return switch (normalized) {
            case "DEBUG", "FINE" -> DEBUG;
            case "INFO", "INFORMATION" -> INFO;
            case "WARN", "WARNING" -> WARN;
            case "ERROR", "SEVERE", "FATAL" -> ERROR;
            case "OFF", "NONE" -> OFF;
            default -> fallback;
        };
    }
}
