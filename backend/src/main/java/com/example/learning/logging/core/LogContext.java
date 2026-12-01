package com.example.learning.logging.core;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 线程上下文（MDC 的最小可用版本）。
 *
 * <p>解决的问题：一次 HTTP 请求会打散成十几条日志，跑在同一个线程池的不同线程上，
 * 单看日志无法还原「这几条属于同一次请求」。给请求分配 traceId 塞进线程上下文，
 * 每条日志自动带上，就能在控制台里按 traceId 串成一条链路。
 *
 * <p>用 {@link ThreadLocal} 而非静态 Map：上下文天然跟随线程，不需要清理别人的状态。
 * 但必须由调用方在 finally 里 {@link #clear()} —— 线程池复用线程，残留的 traceId
 * 会串到下一个请求上，这是这类实现最常见的坑。
 *
 * <p>Spring Boot 3.2+ 默认开启虚拟线程时 ThreadLocal 依然可用（虚拟线程有独立的线程局部存储）。
 */
public final class LogContext {

    /** 约定的 traceId 键名，{@code %X{traceId}} 直接取它。 */
    public static final String TRACE_ID = "traceId";

    private static final ThreadLocal<Map<String, String>> CONTEXT = new ThreadLocal<>();

    private LogContext() {
    }

    public static void put(String key, String value) {
        if (key == null || value == null) {
            return;
        }
        Map<String, String> map = CONTEXT.get();
        if (map == null) {
            map = new HashMap<>(4);
            CONTEXT.set(map);
        }
        map.put(key, value);
    }

    public static String get(String key) {
        Map<String, String> map = CONTEXT.get();
        return map == null ? null : map.get(key);
    }

    public static String getTraceId() {
        return get(TRACE_ID);
    }

    public static void setTraceId(String traceId) {
        put(TRACE_ID, traceId);
    }

    /**
     * 生成一个短 traceId：足够区分同一时刻的并发请求，又不会把日志行撑爆。
     */
    public static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    /**
     * 以指定 traceId 执行一段逻辑，结束后恢复原上下文。
     * 异步线程里想延续调用链时用这个，比手工 set/clear 安全。
     */
    public static void runWith(String traceId, Runnable action) {
        String previous = getTraceId();
        try {
            setTraceId(traceId);
            action.run();
        } finally {
            if (previous == null) {
                remove(TRACE_ID);
            } else {
                setTraceId(previous);
            }
        }
    }

    public static void remove(String key) {
        Map<String, String> map = CONTEXT.get();
        if (map == null) {
            return;
        }
        map.remove(key);
        if (map.isEmpty()) {
            CONTEXT.remove();
        }
    }

    public static void clear() {
        CONTEXT.remove();
    }
}
