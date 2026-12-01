package com.example.learning.logging.web;

import com.example.learning.logging.core.LogContext;
import com.example.learning.logging.core.Logger;
import com.example.learning.logging.core.LoggerFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

/**
 * HTTP 请求日志拦截器 —— 「日志捕获」的入口。
 *
 * <p>做两件事：
 * <ol>
 *   <li>给每个请求分配 traceId，同时写进自研 {@link LogContext} 和 SLF4J 的 MDC，
 *       让「自研 logger 打的日志」和「@Slf4j 打的日志」带上同一个标识，能在页面上串成一条链路；</li>
 *   <li>请求结束时记一条带耗时和状态码的访问日志，慢请求按 WARN、5xx 按 ERROR 分级，
 *       这样日志的级别本身就带了「该不该看」的信息。</li>
 * </ol>
 *
 * <p>清理必须放在 finally：Tomcat 线程池会复用线程，残留的 traceId 会串到下一个请求上。
 */
public class RequestLogInterceptor implements AsyncHandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger("com.example.learning.web.Http");

    private static final String ATTR_START = "selfLog.startNanos";
    private static final String TRACE_HEADER = "X-Trace-Id";
    /** 超过该耗时记为 WARN，用于快速发现慢接口。 */
    private static final long SLOW_MILLIS = 1000;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String traceId = request.getHeader(TRACE_HEADER);
        if (traceId == null || traceId.isBlank()) {
            traceId = LogContext.newTraceId();
        }
        LogContext.setTraceId(traceId);
        MDC.put("traceId", traceId);
        // 响应头回传 traceId：前端报错时把它贴给后端，就能直接定位这一次请求的全部日志
        response.setHeader(TRACE_HEADER, traceId);
        request.setAttribute(ATTR_START, System.nanoTime());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        try {
            String path = request.getRequestURI();
            String query = request.getQueryString();
            String target = query == null || query.isBlank() ? path : path + "?" + query;
            String method = request.getMethod();
            int status = response.getStatus();

            Object start = request.getAttribute(ATTR_START);
            long costMillis = start instanceof Long nanos ? (System.nanoTime() - nanos) / 1_000_000 : -1L;

            if (ex != null) {
                log.error("{} {} 处理异常 status={} 耗时={}ms", method, target, status, costMillis, ex);
            } else if (status >= 500) {
                log.error("{} {} -> {} 耗时={}ms", method, target, status, costMillis);
            } else if (status >= 400) {
                log.warn("{} {} -> {} 耗时={}ms", method, target, status, costMillis);
            } else if (costMillis >= SLOW_MILLIS) {
                log.warn("{} {} -> {} 慢请求 耗时={}ms", method, target, status, costMillis);
            } else {
                log.info("{} {} -> {} 耗时={}ms", method, target, status, costMillis);
            }
        } finally {
            MDC.remove(LogContext.TRACE_ID);
            LogContext.clear();
        }
    }

    /**
     * 异步请求（SSE/DeferredResult）会走这条分支，同步的 afterCompletion 不再被调用，
     * 所以上下文要在这里清掉，否则会漏到线程池的后续请求里。
     */
    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response,
                                               Object handler) {
        MDC.remove(LogContext.TRACE_ID);
        LogContext.clear();
    }
}
