package com.example.learning.logging.bridge;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import com.example.learning.logging.core.LogEvent;
import com.example.learning.logging.core.LogLevel;
import com.example.learning.logging.core.LogManager;

import java.io.PrintStream;
import java.io.PrintWriter;

/**
 * logback 桥接器 —— 让「捕获」覆盖全应用日志。
 *
 * <p>为什么需要它：项目里已有的 {@code @Slf4j}、Spring 内部、第三方库全部走 logback。
 * 自研框架如果只管自己产生的日志，页面就只能看到一个孤岛，
 * 真正的排障价值恰恰在于「业务日志 + 框架日志」在同一个时间轴上。
 *
 * <p>做法是把本类挂到 logback 的 root logger 上，收到事件后转成 {@link LogEvent}
 * 投给 {@link LogManager#capture}。capture 只写内存，不重复写控制台和文件 ——
 * 那些输出 logback 已经做过了，重复写会让每条日志出现两份。
 *
 * <p>特意过滤掉 {@code com.example.learning.logging} 自身的 logback 日志：
 * 日志框架讨论自己会产生递归噪音，而且对排查业务毫无帮助。
 */
public class LogbackCaptureAppender extends AppenderBase<ILoggingEvent> {

    /** 固定名字，便于重复挂载时先摘除，避免 devtools 热重启后一条日志显示两次。 */
    public static final String APPENDER_NAME = "SELF_LOG_CAPTURE";

    private static final String SELF_PACKAGE = "com.example.learning.logging";

    private final LogManager manager;
    private final LogLevel threshold;

    public LogbackCaptureAppender(LogManager manager, LogLevel threshold) {
        this.manager = manager;
        this.threshold = threshold == null ? LogLevel.INFO : threshold;
    }

    @Override
    protected void append(ILoggingEvent event) {
        if (event == null) {
            return;
        }
        LogLevel level = mapLevel(event.getLevel());
        if (level == null || level.weight() < threshold.weight()) {
            return;
        }

        String loggerName = event.getLoggerName();
        if (loggerName != null && loggerName.startsWith(SELF_PACKAGE)) {
            return;
        }

        String traceId = null;
        if (event.getMDCPropertyMap() != null) {
            traceId = event.getMDCPropertyMap().get("traceId");
        }

        Throwable throwable = null;
        if (event.getThrowableProxy() instanceof ThrowableProxy proxy) {
            throwable = new ProxiedThrowable(proxy);
        }

        manager.capture(new LogEvent(
                event.getTimeStamp(),
                level,
                loggerName == null ? "unknown" : loggerName,
                event.getThreadName(),
                traceId,
                event.getFormattedMessage(),
                throwable));
    }

    private static LogLevel mapLevel(Level level) {
        if (level == null) {
            return null;
        }
        return switch (level.toInt()) {
            case Level.DEBUG_INT -> LogLevel.DEBUG;
            case Level.INFO_INT -> LogLevel.INFO;
            case Level.WARN_INT -> LogLevel.WARN;
            case Level.ERROR_INT -> LogLevel.ERROR;
            default -> null;
        };
    }

    /**
     * logback 交给我们的是 {@code ThrowableProxy} 而不是真正的 Throwable，
     * 它只保留了渲染好的堆栈文本。这里包一层，让下游 {@code printStackTrace}
     * 能原样输出——不为了拿堆栈的方便而引入对 logback 内部结构的更深依赖。
     */
    private static final class ProxiedThrowable extends Throwable {

        private final String rendered;

        private ProxiedThrowable(ThrowableProxy proxy) {
            super(proxy.getMessage(), null, false, false);
            this.rendered = ThrowableProxyUtil.asString(proxy);
        }

        @Override
        public void printStackTrace(PrintWriter writer) {
            writer.print(rendered);
            writer.flush();
        }

        @Override
        public void printStackTrace(PrintStream stream) {
            stream.print(rendered);
            stream.flush();
        }
    }
}
