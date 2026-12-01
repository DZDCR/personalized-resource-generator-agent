package com.example.learning.logging.core;

/**
 * Logger 工厂。
 *
 * <p>用法与 SLF4J 完全一致，迁移成本为零：
 * <pre>{@code
 * private static final Logger log = LoggerFactory.getLogger(UploadService.class);
 * }</pre>
 *
 * <p>Logger 按名称缓存复用。缓存放在 {@link LogManager} 里而不是工厂里，
 * 是为了让「同名 logger」在全进程只有一个实例，级别变更能对已有引用立即生效。
 */
public final class LoggerFactory {

    private LoggerFactory() {
    }

    public static Logger getLogger(Class<?> type) {
        if (type == null) {
            throw new IllegalArgumentException("logger type must not be null");
        }
        return LogManager.getDefault().getLogger(type);
    }

    public static Logger getLogger(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("logger name must not be blank");
        }
        return LogManager.getDefault().getLogger(name);
    }
}
