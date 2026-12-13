package com.example.learning.logging;

import ch.qos.logback.classic.LoggerContext;
import com.example.learning.logging.bridge.LogbackCaptureAppender;
import com.example.learning.logging.core.LogManager;
import com.example.learning.logging.core.Logger;
import com.example.learning.logging.core.LoggerFactory;
import com.example.learning.logging.web.OperationLogInterceptor;
import com.example.learning.logging.web.RequestLogInterceptor;
import lombok.RequiredArgsConstructor;
import org.slf4j.ILoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 日志框架的 Spring 接入点。
 *
 * <p>做三件事：
 * <ol>
 *   <li>启动时用 {@code app.logging.*} 重配置 {@link LogManager}（框架本体是单例，这里只是喂配置）；</li>
 *   <li>把 logback 桥接器挂到 root logger，让页面能捕获全应用日志；</li>
 *   <li>注册请求日志拦截器，给每个请求打 traceId 并记录耗时。</li>
 * </ol>
 */
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.logging", name = "enabled", matchIfMissing = true)
public class LoggingConfig implements WebMvcConfigurer, InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(LoggingConfig.class);

    private final LoggingProperties properties;

    /** 业务操作日志：把上传、对话、资源生成等写操作记进审计表。 */
    private final OperationLogInterceptor operationLogInterceptor;

    private LogbackCaptureAppender captureAppender;

    @Override
    public void afterPropertiesSet() {
        LogManager manager = LogManager.getDefault();
        manager.configure(properties.toLogConfig());
        attachLogback(manager);

        log.info("自研日志框架已装配：rootLevel={} 控制台={} 文件={} 内存缓冲={} 异步={} 捕获logback={}",
                manager.effectiveLevel(LoggingConfig.class.getName()).name(),
                properties.getConsole().isEnabled(),
                properties.getFile().isEnabled() ? properties.getFile().getDir() : "关闭",
                properties.getMemory().getCapacity(),
                properties.getAsync().isEnabled(),
                properties.getCapture().isEnabled());
    }

    /**
     * 挂载 logback 桥接。
     * <p>用 try-catch(Throwable) 兜住：项目若改换 log4j2、或 logback 版本不兼容，
     * 后果应该是「页面上少一部分日志」，而不是「应用起不来」。
     */
    private void attachLogback(LogManager manager) {
        if (!properties.getCapture().isEnabled()) {
            return;
        }
        try {
            ILoggerFactory factory = org.slf4j.LoggerFactory.getILoggerFactory();
            if (!(factory instanceof LoggerContext context)) {
                log.warn("当前日志后端不是 logback，跳过捕获桥接：{}", factory.getClass().getName());
                return;
            }
            ch.qos.logback.classic.Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
            // 先摘除同名 appender：热重启会再次执行本方法，不清掉就会每条日志显示两次
            root.detachAppender(LogbackCaptureAppender.APPENDER_NAME);

            captureAppender = new LogbackCaptureAppender(manager, properties.captureLevel());
            captureAppender.setName(LogbackCaptureAppender.APPENDER_NAME);
            captureAppender.setContext(context);
            captureAppender.start();
            root.addAppender(captureAppender);
        } catch (Throwable ex) {
            log.warn("logback 捕获桥接失败，页面将只显示自研框架产生的日志：{}", ex.toString());
        }
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RequestLogInterceptor())
                .addPathPatterns("/api/**")
                // SSE 是长连接，记录它的「耗时」没有意义，会在流关闭时输出一条几十分钟的假数据
                .excludePathPatterns("/api/logs/stream");

        // 操作日志只关心「改数据」的请求，登录与权限管理已有各自的审计事件，交给拦截器内部排除
        registry.addInterceptor(operationLogInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/logs/stream");
    }

    @Override
    public void destroy() {
        try {
            ILoggerFactory factory = org.slf4j.LoggerFactory.getILoggerFactory();
            if (factory instanceof LoggerContext context) {
                context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)
                        .detachAppender(LogbackCaptureAppender.APPENDER_NAME);
            }
        } catch (Throwable ignored) {
            // 关闭阶段无补救手段
        }
        if (captureAppender != null) {
            captureAppender.stop();
        }
        // 关闭前刷盘，最后几条日志不留在 Buffer 里
        LogManager.getDefault().shutdown();
    }
}
