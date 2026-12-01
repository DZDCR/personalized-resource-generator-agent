package com.example.learning.logging.core;

/**
 * 日志输出端（Appender）。
 *
 * <p>框架只负责「产生事件」，落地到哪里由 Appender 决定：控制台、文件、内存缓冲，
 * 或未来接 Kafka / 远程采集。新增输出方式不需要改动 Logger 与 LoggerFactory。
 *
 * <p>实现约定：
 * <ul>
 *   <li>append 必须能在任意线程被调用（多数实现会被 AsyncAppender 串行化）</li>
 *   <li>append 内部不允许抛异常，也不允许反向调用 Logger —— 否则写日志失败会引发新的日志，
 *       形成递归刷屏甚至栈溢出</li>
 * </ul>
 */
public interface Appender extends AutoCloseable {

    /** 用于日志自身诊断与统计展示。 */
    String name();

    void append(LogEvent event);

    /** 把缓冲区刷到目标介质。默认无操作。 */
    default void flush() {
    }

    @Override
    default void close() {
    }
}
