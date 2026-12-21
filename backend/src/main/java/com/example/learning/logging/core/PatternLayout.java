package com.example.learning.logging.core;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 日志格式化器：把 {@link LogEvent} 渲染成一行文本。
 *
 * <p>自研而非复用其他实现，是因为「输出格式」是日志框架最需要按项目定制的一环，
 * 而且它的逻辑不复杂：把模式串切成「字面量 + 占位指令」token 列表，渲染时顺序拼接。
 * 解析只在构造时做一次，热路径上没有字符串扫描。
 *
 * <p>支持的指令：
 * <ul>
 *   <li>{@code %d{yyyy-MM-dd HH:mm:ss.SSS}} / {@code %date} —— 时间</li>
 *   <li>{@code %-5level} / {@code %p} —— 级别，支持宽度与左对齐</li>
 *   <li>{@code %logger{36}} / {@code %c} —— logger 名，花括号是最大长度（保留右端）</li>
 *   <li>{@code %thread} / {@code %t} —— 线程名</li>
 *   <li>{@code %msg} / {@code %m} —— 消息</li>
 *   <li>{@code %X{traceId}} / {@code %traceId} —— 线程上下文</li>
 *   <li>{@code %ex} —— 异常堆栈（无异常时输出空）</li>
 *   <li>{@code %n} —— 换行</li>
 * </ul>
 */
public final class PatternLayout {

    /** 默认格式：与控制台习惯一致，同时带上 traceId 与异常堆栈，方便排查。 */
    public static final String DEFAULT_PATTERN =
            "%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%thread] [%X{traceId}] %logger{36} - %msg%n%ex";

    /** 文件格式：额外带 traceId 与异常堆栈，便于事后按链路检索。 */
    public static final String FILE_PATTERN =
            "%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%thread] [%X{traceId}] %logger{40} - %msg%n%ex";

    private static final Map<String, DateTimeFormatter> FORMATTER_CACHE = new ConcurrentHashMap<>();

    private final String pattern;
    private final List<Part> parts;

    public PatternLayout(String pattern) {
        this.pattern = pattern == null || pattern.isBlank() ? DEFAULT_PATTERN : pattern;
        this.parts = parse(this.pattern);
    }

    public String getPattern() {
        return pattern;
    }

    public String format(LogEvent event) {
        StringBuilder sb = new StringBuilder(128);
        for (Part part : parts) {
            part.render(sb, event);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // 解析
    // ------------------------------------------------------------------

    private interface Part {
        void render(StringBuilder sb, LogEvent event);
    }

    private static List<Part> parse(String pattern) {
        List<Part> parts = new ArrayList<>();
        StringBuilder literal = new StringBuilder();
        int i = 0;
        int length = pattern.length();

        while (i < length) {
            char c = pattern.charAt(i);
            if (c != '%') {
                literal.append(c);
                i++;
                continue;
            }

            // '%' 结尾没有任何指令，按字面量处理
            if (i + 1 >= length) {
                literal.append(c);
                break;
            }

            if (literal.length() > 0) {
                String text = literal.toString();
                parts.add((sb, e) -> sb.append(text));
                literal.setLength(0);
            }

            int cursor = i + 1;
            boolean leftAlign = false;
            if (pattern.charAt(cursor) == '-') {
                leftAlign = true;
                cursor++;
            }

            int widthStart = cursor;
            while (cursor < length && Character.isDigit(pattern.charAt(cursor))) {
                cursor++;
            }
            int width = widthStart == cursor ? 0 : Integer.parseInt(pattern.substring(widthStart, cursor));

            int nameStart = cursor;
            while (cursor < length && (Character.isLetterOrDigit(pattern.charAt(cursor)))) {
                cursor++;
            }
            String name = pattern.substring(nameStart, cursor);
            if (name.isEmpty()) {
                // 非法指令（如 "%%"），当作字面量 '%' 输出
                literal.append('%');
                i = nameStart;
                continue;
            }

            String option = null;
            if (cursor < length && pattern.charAt(cursor) == '{') {
                int close = pattern.indexOf('}', cursor);
                if (close > 0) {
                    option = pattern.substring(cursor + 1, close);
                    cursor = close + 1;
                }
            }

            parts.add(createPart(name, option, width, leftAlign));
            i = cursor;
        }

        if (literal.length() > 0) {
            String text = literal.toString();
            parts.add((sb, e) -> sb.append(text));
        }
        return parts;
    }

    private static Part createPart(String name, String option, int width, boolean leftAlign) {
        return switch (name) {
            case "d", "date" -> {
                DateTimeFormatter formatter = timeFormatter(option);
                yield (sb, e) -> pad(sb, formatter.format(Instant.ofEpochMilli(e.timestamp())
                        .atZone(ZoneId.systemDefault())), width, leftAlign);
            }
            case "level", "p" -> (sb, e) -> pad(sb, e.level().name(), width, leftAlign);
            case "logger", "c", "lo" -> {
                int max = option == null ? 0 : parseIntOr(option, 0);
                yield (sb, e) -> pad(sb, abbreviate(e.loggerName(), max), width, leftAlign);
            }
            case "thread", "t" -> (sb, e) -> pad(sb, e.threadName(), width, leftAlign);
            case "msg", "m", "message" -> (sb, e) -> sb.append(e.message());
            case "X", "traceId", "tid" -> {
                String key = option == null ? LogContext.TRACE_ID : option;
                yield (sb, e) -> {
                    String value = LogContext.TRACE_ID.equals(key) ? e.traceId() : LogContext.get(key);
                    if (value != null) {
                        pad(sb, value, width, leftAlign);
                    }
                };
            }
            case "ex", "throwable", "exception" -> (sb, e) -> {
                if (e.hasThrowable()) {
                    sb.append(stackTrace(e.throwable()));
                }
            };
            case "n" -> (sb, e) -> sb.append(System.lineSeparator());
            default -> (sb, e) -> sb.append('%').append(name);
        };
    }

    private static DateTimeFormatter timeFormatter(String option) {
        String format = option == null || option.isBlank() ? "yyyy-MM-dd HH:mm:ss.SSS" : option;
        return FORMATTER_CACHE.computeIfAbsent(format, f -> DateTimeFormatter.ofPattern(f));
    }

    private static int parseIntOr(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    /** 宽度对齐：width 为 0 时原样输出。 */
    private static void pad(StringBuilder sb, String text, int width, boolean leftAlign) {
        if (text == null) {
            text = "";
        }
        int gap = width - text.length();
        if (gap <= 0) {
            sb.append(text);
            return;
        }
        if (leftAlign) {
            sb.append(text);
            for (int i = 0; i < gap; i++) {
                sb.append(' ');
            }
        } else {
            for (int i = 0; i < gap; i++) {
                sb.append(' ');
            }
            sb.append(text);
        }
    }

    /**
     * 长 logger 名缩写为「. + 末尾 N 个字符」，与控制台日志习惯一致：
     * {@code com.example.learning.service.UploadService} + 20 -> {@code .learning.UploadService}
     */
    private static String abbreviate(String loggerName, int max) {
        if (loggerName == null) {
            return "?";
        }
        if (max <= 0 || loggerName.length() <= max) {
            return loggerName;
        }
        return "." + loggerName.substring(loggerName.length() - max + 1);
    }

    private static String stackTrace(Throwable throwable) {
        StringWriter sw = new StringWriter(512);
        try (PrintWriter pw = new PrintWriter(sw)) {
            throwable.printStackTrace(pw);
        }
        return sw.toString();
    }
}
