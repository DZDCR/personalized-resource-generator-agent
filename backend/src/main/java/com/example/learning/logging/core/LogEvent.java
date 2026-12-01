package com.example.learning.logging.core;

/**
 * 一条日志事件 —— 框架内部流转的唯一数据载体。
 *
 * <p>设计上刻意做成不可变 record：一条事件会被控制台、文件、内存缓冲（进而被 SSE 推给浏览器）
 * 多个下游同时消费，可变对象在这里是并发事故的温床。
 *
 * @param timestamp  毫秒时间戳
 * @param level      级别
 * @param loggerName 产生日志的 logger 名称（通常是类全名，也是级别继承的依据）
 * @param threadName 线程名（虚拟线程下同样有意义）
 * @param traceId    链路标识，取自 {@link LogContext}，可能为空
 * @param message    已按 {@code {}} 占位符渲染完成的消息
 * @param throwable  关联异常，可能为空
 */
public record LogEvent(
        long timestamp,
        LogLevel level,
        String loggerName,
        String threadName,
        String traceId,
        String message,
        Throwable throwable) {

    public boolean hasThrowable() {
        return throwable != null;
    }
}
