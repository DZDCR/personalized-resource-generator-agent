package com.example.learning.logging.core;

import java.util.Arrays;

/**
 * 日志门面：业务代码唯一接触的入口。
 *
 * <p>每次调用都是「先判级别、后拼消息」：级别不满足时连 {@code toString()} 都不会触发。
 * 这一点比日志本身写得多漂亮更重要 —— 一条 DEBUG 日志的参数如果是
 * {@code JSON.toJson(大对象)}，在 INFO 级别下也应该完全没有开销。
 *
 * <p>占位符用 {@code {}}，参数里的最后一个 {@link Throwable} 会被自动识别为异常并打印堆栈，
 * 这是 SLF4J 的既有习惯，也被绝大多数 Java 开发者的直觉接受：{@code log.error("失败 id={}", id, ex)}。
 */
public final class Logger {

    private final String name;
    private final LogManager manager;

    Logger(String name, LogManager manager) {
        this.name = name;
        this.manager = manager;
    }

    public String getName() {
        return name;
    }

    public boolean isEnabled(LogLevel level) {
        return manager.isEnabled(name, level);
    }

    public boolean isDebugEnabled() {
        return isEnabled(LogLevel.DEBUG);
    }

    public boolean isInfoEnabled() {
        return isEnabled(LogLevel.INFO);
    }

    public void debug(String pattern, Object... args) {
        log(LogLevel.DEBUG, pattern, args);
    }

    public void info(String pattern, Object... args) {
        log(LogLevel.INFO, pattern, args);
    }

    public void warn(String pattern, Object... args) {
        log(LogLevel.WARN, pattern, args);
    }

    public void error(String pattern, Object... args) {
        log(LogLevel.ERROR, pattern, args);
    }

    /**
     * 通用出口。级别判定放在最前面，是为了让「关闭的日志」成本接近于零。
     */
    public void log(LogLevel level, String pattern, Object... args) {
        if (level == null || !manager.isEnabled(name, level)) {
            return;
        }

        Throwable throwable = null;
        Object[] effectiveArgs = args;
        if (args != null && args.length > 0 && args[args.length - 1] instanceof Throwable t) {
            throwable = t;
            effectiveArgs = Arrays.copyOf(args, args.length - 1);
        }

        String message = MessageFormatter.format(pattern, effectiveArgs);
        LogEvent event = new LogEvent(
                System.currentTimeMillis(),
                level,
                name,
                Thread.currentThread().getName(),
                LogContext.getTraceId(),
                message,
                throwable);
        manager.dispatch(event);
    }

    @Override
    public String toString() {
        return "Logger[" + name + "]";
    }
}
