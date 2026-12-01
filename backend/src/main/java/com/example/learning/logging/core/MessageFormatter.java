package com.example.learning.logging.core;

/**
 * {@code {}} 占位符渲染器。
 *
 * <p>不用 {@link String#format(String, Object...)} 的原因有两点：
 * 一是 {@code %} 前缀在日志里出现频率不低（例如 "进度 80%"），会被误当成格式符；
 * 二是 {@code %s} 的位置参数与日志参数顺序强绑定，加参数就得改格式串。
 * SLF4J 风格的 {@code {}} 更贴合日志场景，这里做一个自包含的实现。
 *
 * <p>支持 {@code \{\}} 转义输出字面量 {@code {}}，与 SLF4J 行为一致。
 */
public final class MessageFormatter {

    private static final String DELIMITER = "{}";
    private static final Object[] EMPTY_ARGS = new Object[0];

    private MessageFormatter() {
    }

    public static String format(String pattern, Object... args) {
        if (pattern == null) {
            return "null";
        }
        Object[] effectiveArgs = args == null ? EMPTY_ARGS : args;
        // 快速路径：没有参数也没有转义符，原样返回（日志里绝大多数情况走这里）
        if (effectiveArgs.length == 0 && pattern.indexOf('\\') < 0) {
            return pattern;
        }

        int length = pattern.length();
        StringBuilder sb = new StringBuilder(length + 32);
        int argIndex = 0;
        int cursor = 0;

        while (cursor < length) {
            int hit = pattern.indexOf(DELIMITER, cursor);
            if (hit < 0) {
                sb.append(pattern, cursor, length);
                break;
            }

            // 转义：\{} 输出字面量 {}，不消耗参数
            if (hit > 0 && pattern.charAt(hit - 1) == '\\') {
                sb.append(pattern, cursor, hit - 1).append(DELIMITER);
                cursor = hit + DELIMITER.length();
                continue;
            }

            sb.append(pattern, cursor, hit);
            if (argIndex < effectiveArgs.length) {
                sb.append(safe(effectiveArgs[argIndex++]));
            } else {
                // 参数不够时保留占位符，比静默抹掉更容易发现漏传
                sb.append(DELIMITER);
            }
            cursor = hit + DELIMITER.length();
        }

        return sb.toString();
    }

    /**
     * 单独渲染，避免 toString() 抛异常把日志链路带崩。
     */
    private static String safe(Object value) {
        if (value == null) {
            return "null";
        }
        try {
            return String.valueOf(value);
        } catch (RuntimeException ex) {
            return "<toString() failed: " + ex.getClass().getName() + ">";
        }
    }
}
