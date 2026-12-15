package com.example.learning.logging.web;

import com.example.learning.logging.core.LogChannel;
import com.example.learning.logging.core.LogEvent;
import com.example.learning.logging.core.MemoryAppender;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 日志的对外展示模型（给浏览器用）。
 *
 * <p>不直接把内部 {@link LogEvent} 序列化出去，原因有三：
 * 内部对象带有 {@link Throwable}，Jackson 序列化它会得到一大坨嵌套结构，且可能触发循环引用；
 * 前端不需要毫秒时间戳之外的时间格式；shortLogger 这类「展示用派生字段」属于 UI 概念，
 * 不该污染框架内部模型。
 *
 * @param seq          单调递增序号，前端用于增量合并与去重
 * @param timestamp    毫秒时间戳，用于排序
 * @param time         格式化后的时间
 * @param level        级别
 * @param channel      通道（SYSTEM / OPERATION / LOGIN），由 logger 与消息推导
 * @param logger       logger 全名
 * @param shortLogger  简化名（最后两段），表格里显示更清爽
 * @param thread       线程名
 * @param traceId      链路标识，可能为空
 * @param message      消息
 * @param throwable    异常堆栈文本，无异常为 null
 */
public record LogItem(
        long seq,
        long timestamp,
        String time,
        String level,
        String channel,
        String logger,
        String shortLogger,
        String thread,
        String traceId,
        String message,
        String throwable) {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    public static LogItem of(MemoryAppender.StoredLog stored) {
        LogEvent event = stored.event();
        return new LogItem(
                stored.seq(),
                event.timestamp(),
                TIME_FORMAT.format(Instant.ofEpochMilli(event.timestamp()).atZone(ZoneId.systemDefault())),
                event.level().name(),
                LogChannel.of(event.loggerName(), event.message()).name(),
                event.loggerName(),
                shorten(event.loggerName()),
                event.threadName(),
                event.traceId(),
                event.message(),
                renderThrowable(event.throwable()));
    }

    /**
     * 简化名（最后两段），表格里显示用；logger 搜索也复用它，
     * 保证「用户照着屏幕上的文字搜」与「后端匹配规则」是同一套。
     */
    static String shorten(String loggerName) {
        if (loggerName == null) {
            return "?";
        }
        int lastDot = loggerName.lastIndexOf('.');
        if (lastDot <= 0) {
            return loggerName;
        }
        int prevDot = loggerName.lastIndexOf('.', lastDot - 1);
        return prevDot < 0 ? loggerName : loggerName.substring(prevDot + 1);
    }

    public static String renderThrowable(Throwable throwable) {
        if (throwable == null) {
            return null;
        }
        StringWriter sw = new StringWriter(512);
        try (PrintWriter pw = new PrintWriter(sw)) {
            throwable.printStackTrace(pw);
        }
        return sw.toString();
    }
}
