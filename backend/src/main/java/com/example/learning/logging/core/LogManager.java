package com.example.learning.logging.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 日志框架的中枢：持有 Appender 链、维护级别继承、组装事件。
 *
 * <p>为什么用单例静态入口而不是 Spring Bean：
 * 日志的产生点遍布各处，很多发生在容器就绪之前（比如 Bean 初始化、类加载期）。
 * 单例 + 惰性默认配置保证任何时刻调用都能工作；Spring 只是在启动时「重配置」它，
 * 而不是「创建」它。
 *
 * <p>级别继承规则（与主流日志框架一致）：
 * 配置了 {@code com.example.learning.agent=DEBUG} 时，
 * {@code com.example.learning.agent.TutorAgent} 也会命中 DEBUG —— 逐级去掉包名后缀去匹配，
 * 这样一条配置能覆盖整棵子树，不用为每个类单独写一行。
 */
public final class LogManager {

    private static final LogManager INSTANCE = new LogManager();

    private final ConcurrentHashMap<String, Logger> loggers = new ConcurrentHashMap<>();
    /** 显式配置的级别，key 可以是类全名或包名。 */
    private final ConcurrentHashMap<String, LogLevel> explicitLevels = new ConcurrentHashMap<>();
    /** 级别解析结果缓存，避免每条日志都做一次字符串前缀回溯。 */
    private final ConcurrentHashMap<String, LogLevel> levelCache = new ConcurrentHashMap<>();

    private final CopyOnWriteArrayList<Consumer<MemoryAppender.StoredLog>> memoryListeners = new CopyOnWriteArrayList<>();

    private volatile LogLevel rootLevel = LogLevel.INFO;
    private volatile Appender rootAppender;
    /** 只写内存的链路，供 logback 桥接使用，避免和 logback 自身的输出重复。 */
    private volatile Appender captureAppender;
    private volatile MemoryAppender memoryAppender;
    private volatile boolean configured;

    private LogManager() {
    }

    public static LogManager getDefault() {
        return INSTANCE;
    }

    // ------------------------------------------------------------------
    // 装配
    // ------------------------------------------------------------------

    /**
     * 按配置重建整条输出链。可在运行期重复调用（例如配置热更新）。
     */
    public synchronized void configure(LogConfig config) {
        shutdownInternal();

        this.rootLevel = config.getRootLevel() == null ? LogLevel.INFO : config.getRootLevel();
        this.explicitLevels.clear();
        if (config.getLevels() != null) {
            this.explicitLevels.putAll(config.getLevels());
        }
        this.levelCache.clear();

        MemoryAppender memory = config.isMemoryEnabled() ? new MemoryAppender(config.getMemoryCapacity()) : null;
        this.memoryAppender = memory;
        if (memory != null) {
            // configure 会重建 memoryAppender，把外部订阅者重新挂上，否则页面实时流会静默断掉
            memoryListeners.forEach(memory::addListener);
        }

        List<Appender> sinks = new ArrayList<>(3);
        if (config.isConsoleEnabled()) {
            sinks.add(new ConsoleAppender(new PatternLayout(config.getConsolePattern()), config.isConsoleColor()));
        }
        if (config.isFileEnabled()) {
            sinks.add(new FileAppender(config.getFileDir(), config.getFileBaseName(),
                    new PatternLayout(config.getFilePattern()),
                    config.getFileMaxSizeBytes(), config.getFileMaxHistoryDays()));
        }
        if (memory != null) {
            sinks.add(memory);
        }

        Appender composite = new CompositeAppender(sinks.toArray(Appender[]::new));
        this.rootAppender = config.isAsyncEnabled()
                ? new AsyncAppender(composite, config.getAsyncQueueCapacity())
                : composite;

        this.captureAppender = memory == null
                ? null
                : (config.isAsyncEnabled()
                    ? new AsyncAppender(new CompositeAppender(memory), config.getAsyncQueueCapacity())
                    : new CompositeAppender(memory));

        this.configured = true;
    }

    public synchronized void shutdown() {
        shutdownInternal();
        configured = false;
    }

    private void shutdownInternal() {
        Appender current = rootAppender;
        rootAppender = null;
        if (current != null) {
            current.close();
        }
        Appender capture = captureAppender;
        captureAppender = null;
        if (capture != null) {
            capture.close();
        }
        memoryAppender = null;
    }

    /** 未显式配置时的兜底：只打控制台，保证任何环境下都有输出。 */
    private void ensureConfigured() {
        if (configured) {
            return;
        }
        synchronized (this) {
            if (configured) {
                return;
            }
            LogConfig fallback = new LogConfig()
                    .setFileEnabled(false)
                    .setAsyncEnabled(false)
                    .setMemoryEnabled(true);
            configure(fallback);
        }
    }

    // ------------------------------------------------------------------
    // 级别
    // ------------------------------------------------------------------

    public LogLevel effectiveLevel(String loggerName) {
        if (loggerName == null || loggerName.isEmpty()) {
            return rootLevel;
        }
        LogLevel cached = levelCache.get(loggerName);
        if (cached != null) {
            return cached;
        }

        LogLevel resolved = rootLevel;
        String key = loggerName;
        while (true) {
            LogLevel explicit = explicitLevels.get(key);
            if (explicit != null) {
                resolved = explicit;
                break;
            }
            int dot = key.lastIndexOf('.');
            if (dot < 0) {
                break;
            }
            key = key.substring(0, dot);
        }

        levelCache.put(loggerName, resolved);
        return resolved;
    }

    public boolean isEnabled(String loggerName, LogLevel eventLevel) {
        LogLevel threshold = effectiveLevel(loggerName);
        return threshold != LogLevel.OFF && threshold.allows(eventLevel);
    }

    /** 运行期改级别：立即生效，并清掉解析缓存。 */
    public void setLevel(String nameOrPackage, LogLevel level) {
        if (nameOrPackage == null || level == null) {
            return;
        }
        explicitLevels.put(nameOrPackage, level);
        levelCache.clear();
    }

    // ------------------------------------------------------------------
    // 事件分派
    // ------------------------------------------------------------------

    public void dispatch(LogEvent event) {
        ensureConfigured();
        Appender appender = rootAppender;
        if (appender != null) {
            appender.append(event);
        }
    }

    /**
     * 外部日志源（logback）投递进来的事件：只进内存与 SSE，不再写控制台/文件，
     * 因为那些输出 logback 已经做了，重复写会让每条日志出现两份。
     */
    public void capture(LogEvent event) {
        ensureConfigured();
        Appender appender = captureAppender;
        if (appender != null) {
            appender.append(event);
        }
    }

    public Logger getLogger(String name) {
        return loggers.computeIfAbsent(name, n -> new Logger(n, this));
    }

    public Logger getLogger(Class<?> type) {
        return getLogger(type.getName());
    }

    // ------------------------------------------------------------------
    // 内存缓冲（页面查看 / 实时推送）
    // ------------------------------------------------------------------

    /**
     * 订阅新日志。即使当前还没配置好，也会在配置完成后自动挂上。
     */
    public void addMemoryListener(Consumer<MemoryAppender.StoredLog> listener) {
        memoryListeners.add(listener);
        MemoryAppender current = memoryAppender;
        if (current != null) {
            current.addListener(listener);
        }
    }

    public void removeMemoryListener(Consumer<MemoryAppender.StoredLog> listener) {
        memoryListeners.remove(listener);
        MemoryAppender current = memoryAppender;
        if (current != null) {
            current.removeListener(listener);
        }
    }

    public MemoryAppender getMemoryAppender() {
        ensureConfigured();
        return memoryAppender;
    }

    /**
     * 运行期状态快照，供 /api/logs/stats 展示。
     */
    public Map<String, Object> stats() {
        ensureConfigured();
        MemoryAppender memory = memoryAppender;
        Appender current = rootAppender;
        Map<String, Object> stats = new java.util.LinkedHashMap<>();
        stats.put("rootLevel", rootLevel.name());
        stats.put("appenders", current == null ? "none" : current.name());
        stats.put("memoryCapacity", memory == null ? 0 : memory.capacity());
        stats.put("memorySize", memory == null ? 0 : memory.size());
        stats.put("totalAppended", memory == null ? 0 : memory.totalAppended());
        stats.put("evicted", memory == null ? 0 : memory.evicted());
        stats.put("lastSeq", memory == null ? 0 : memory.lastSeq());
        if (current instanceof AsyncAppender async) {
            stats.put("asyncQueueSize", async.queueSize());
            stats.put("asyncHandled", async.handled());
            stats.put("asyncDropped", async.dropped());
        }
        return stats;
    }
}
