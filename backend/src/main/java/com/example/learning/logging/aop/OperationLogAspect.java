package com.example.learning.logging.aop;

import com.example.learning.common.ApiResult;
import com.example.learning.logging.entity.SysOperationLog;
import com.example.learning.logging.repository.SysOperationLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.MDC;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.Method;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 操作日志切面（AOP）。
 *
 * <p>拦截所有控制器方法：只记录写操作（POST / PUT / PATCH / DELETE）或显式标注
 * {@link OperationLog} 的方法；GET 查询不落库，避免读请求把操作日志表撑爆。
 * 登录认证（/api/auth/**）、日志演示（/api/logs/**）、学习行为埋点（/api/telemetry/**）
 * 有各自的审计或高频通道，这里排除，避免重复与噪声。
 *
 * <p>切面做三件事：
 * <ol>
 *   <li>记录方法入参（脱敏、截断）、返回值摘要、耗时、操作人、traceId、客户端 IP；</li>
 *   <li>通过 SLF4J 打一条带 traceId 的操作日志（进 logback 的 system.log 与日志控制台）；</li>
 *   <li>写入 sys_operation_log 表持久化；落库失败只记服务端错误日志，绝不影响业务结果。</li>
 * </ol>
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class OperationLogAspect {

    private static final Set<String> EXCLUDED_PREFIXES = Set.of(
            "/api/logs", "/api/telemetry", "/api/auth/", "/api/auth");
    private static final int MAX_PARAM_LENGTH = 2000;
    private static final int MAX_ERROR_LENGTH = 1000;

    private final SysOperationLogRepository operationLogRepository;
    private final ObjectMapper objectMapper;

    // 业务域重组后控制器分散在各领域包下（resource/im/assessment/...），
    // 这里按类名统一拦截所有 *Controller，避免重组后操作日志只剩认证模块。
    @Around("execution(public * com.example.learning..*Controller.*(..))")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        HttpServletRequest request = currentRequest();
        Method method = resolveMethod(joinPoint);
        OperationLog annotation = method == null ? null : AnnotatedElementUtils.findMergedAnnotation(method, OperationLog.class);
        boolean writeRequest = isWriteRequest(method);

        String uri = request == null ? "" : request.getRequestURI();
        if (annotation == null && !writeRequest) {
            return joinPoint.proceed();
        }
        if (isExcluded(uri)) {
            return joinPoint.proceed();
        }

        long start = System.nanoTime();
        Object result = null;
        Throwable failure = null;
        try {
            result = joinPoint.proceed();
            return result;
        } catch (Throwable ex) {
            failure = ex;
            throw ex;
        } finally {
            long costMs = (System.nanoTime() - start) / 1_000_000L;
            record(joinPoint, method, annotation, request, result, failure, costMs);
        }
    }

    // ------------------------------------------------------------------
    // 记录
    // ------------------------------------------------------------------

    private void record(ProceedingJoinPoint joinPoint, Method method, OperationLog annotation,
                        HttpServletRequest request, Object result, Throwable failure, long costMs) {
        try {
            SysOperationLog entry = new SysOperationLog();
            entry.setTraceId(currentTraceId());
            entry.setUsername(currentUsername());
            entry.setModule(resolveModule(joinPoint, annotation));
            entry.setAction(resolveAction(method, annotation));
            entry.setDescription(annotation == null || annotation.description().isBlank()
                    ? null : annotation.description());
            entry.setHttpMethod(request == null ? null : request.getMethod());
            entry.setRequestUri(request == null ? null : truncate(fullUri(request), 512));
            entry.setRequestParams(serializeArgs(joinPoint.getArgs()));
            entry.setCostMs(costMs);
            entry.setClientIp(resolveClientIp(request));
            entry.setCreatedAt(Instant.now());

            ApiResult<?> apiResult = result instanceof ApiResult<?> r ? r : null;
            entry.setSuccess(failure == null && (apiResult == null || apiResult.getCode() == 0));
            if (apiResult != null) {
                entry.setResultCode(String.valueOf(apiResult.getCode()));
                entry.setResultMessage(truncate(apiResult.getMessage(), 500));
            } else if (failure == null) {
                entry.setResultCode("0");
            } else {
                entry.setResultCode("500");
            }
            if (failure != null) {
                entry.setExceptionType(failure.getClass().getName());
                entry.setErrorMessage(truncate(failure.toString(), MAX_ERROR_LENGTH));
            }

            if (entry.isSuccess()) {
                log.info("[操作日志] module={} action={} user={} {} {} cost={}ms traceId={}",
                        entry.getModule(), entry.getAction(), entry.getUsername(),
                        entry.getHttpMethod(), entry.getRequestUri(), costMs, entry.getTraceId());
            } else {
                log.error("[操作日志] module={} action={} user={} {} {} 失败={} cost={}ms traceId={}",
                        entry.getModule(), entry.getAction(), entry.getUsername(),
                        entry.getHttpMethod(), entry.getRequestUri(), entry.getErrorMessage(),
                        costMs, entry.getTraceId(), failure);
            }

            try {
                operationLogRepository.save(entry);
            } catch (Exception saveEx) {
                // 操作日志落库失败不能改变业务结果，但必须留下错误日志便于排查
                log.error("操作日志落库失败 module={} action={}", entry.getModule(), entry.getAction(), saveEx);
            }
        } catch (Exception ex) {
            // 切面自身异常绝不能影响业务方法
            log.error("操作日志切面处理异常", ex);
        }
    }

    // ------------------------------------------------------------------
    // 信息提取
    // ------------------------------------------------------------------

    private static Method resolveMethod(ProceedingJoinPoint joinPoint) {
        if (joinPoint.getSignature() instanceof MethodSignature signature) {
            return signature.getMethod();
        }
        return null;
    }

    /** 是否写请求：@RequestMapping 的 method 含 GET 以外的方法（未限定方法时按写处理）。 */
    private static boolean isWriteRequest(Method method) {
        if (method == null) {
            return false;
        }
        RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
        if (mapping == null) {
            return false;
        }
        if (mapping.method().length == 0) {
            return true;
        }
        for (var httpMethod : mapping.method()) {
            if (!"GET".equalsIgnoreCase(httpMethod.name()) && !"HEAD".equalsIgnoreCase(httpMethod.name())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isExcluded(String uri) {
        for (String prefix : EXCLUDED_PREFIXES) {
            if (uri.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String resolveModule(ProceedingJoinPoint joinPoint, OperationLog annotation) {
        if (annotation != null && !annotation.module().isBlank()) {
            return annotation.module();
        }
        String simpleName = joinPoint.getTarget().getClass().getSimpleName();
        return simpleName.endsWith("Controller")
                ? simpleName.substring(0, simpleName.length() - "Controller".length())
                : simpleName;
    }

    private static String resolveAction(Method method, OperationLog annotation) {
        if (annotation != null && !annotation.action().isBlank()) {
            return annotation.action();
        }
        return method == null ? "unknown" : method.getName();
    }

    private String currentTraceId() {
        String traceId = MDC.get("traceId");
        return traceId == null || traceId.isBlank() ? null : traceId;
    }

    private static String currentUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return "anonymous";
        }
        String name = authentication.getName();
        return name == null || name.isBlank() ? "anonymous" : truncate(name, 64);
    }

    private static HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }

    private static String fullUri(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String query = request.getQueryString();
        return query == null || query.isBlank() ? uri : uri + "?" + query;
    }

    private static String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return truncate((comma > 0 ? forwarded.substring(0, comma) : forwarded).trim(), 64);
        }
        return truncate(request.getRemoteAddr(), 64);
    }

    /** 参数序列化：跳过 Servlet 对象、文件、认证主体，密码类字段打码。 */
    private String serializeArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return null;
        }
        List<Object> safe = new ArrayList<>();
        for (Object arg : args) {
            if (arg == null || arg instanceof ServletRequest || arg instanceof ServletResponse
                    || arg instanceof MultipartFile || arg instanceof BindingResult
                    || arg instanceof Authentication || arg instanceof Principal) {
                continue;
            }
            safe.add(arg);
        }
        if (safe.isEmpty()) {
            return null;
        }
        try {
            String json = objectMapper.writeValueAsString(safe);
            // 请求体/参数里出现密码、令牌、密钥一律打码，避免日志泄露凭据
            json = json.replaceAll("(?i)\"(password|newPassword|oldPassword|token|accessToken|refreshToken|secret|authorization)\"\\s*:\\s*\"[^\"]*\"",
                    "\"$1\":\"***\"");
            return truncate(json, MAX_PARAM_LENGTH);
        } catch (Exception ex) {
            return truncate(String.valueOf(safe), MAX_PARAM_LENGTH);
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max) + "...(truncated)";
    }
}
