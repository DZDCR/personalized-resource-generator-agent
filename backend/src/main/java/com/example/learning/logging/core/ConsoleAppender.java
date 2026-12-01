package com.example.learning.logging.core;

import java.io.PrintStream;

/**
 * 控制台输出端。
 *
 * <p>直接用 {@link System#out} 而不是注入 PrintStream，是为了让框架在 Spring 容器之外
 * （单元测试、main 方法、启动早期）也能工作，不必依赖运行环境。
 *
 * <p>颜色默认关闭：Windows 的部分终端（老版本 cmd、被重定向的输出）不识别 ANSI 转义序列，
 * 开启后会看到一堆 {@code ←[32m} 噪声，比没有颜色更难受。
 */
public final class ConsoleAppender implements Appender {

    private static final String RESET = "\u001B[0m";

    private final PatternLayout layout;
    private final PrintStream out;
    private final boolean ansiColor;

    public ConsoleAppender(PatternLayout layout) {
        this(layout, false);
    }

    public ConsoleAppender(PatternLayout layout, boolean ansiColor) {
        this.layout = layout;
        this.out = System.out;
        this.ansiColor = ansiColor;
    }

    @Override
    public String name() {
        return "console";
    }

    @Override
    public void append(LogEvent event) {
        String line = layout.format(event);
        out.print(ansiColor ? colorize(event.level(), line) : line);
    }

    @Override
    public void flush() {
        out.flush();
    }

    private static String colorize(LogLevel level, String line) {
        String color = switch (level) {
            case DEBUG -> "\u001B[36m";
            case INFO -> "\u001B[32m";
            case WARN -> "\u001B[33m";
            case ERROR -> "\u001B[31m";
            default -> null;
        };
        return color == null ? line : color + line + RESET;
    }
}
