package com.example.learning.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理器：统一将异常转换为 ApiResult。
 * 业务异常使用 BizException，未知异常记日志后返回通用错误。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    @ResponseStatus(HttpStatus.OK)
    public ApiResult<Object> handleBiz(BizException ex) {
        return ApiResult.error(ex.getCode(), ex.getMessage(), ex.getData());
    }

    /**
     * 方法级鉴权失败（@PreAuthorize）。这类异常在 Controller 内部抛出，
     * 走不到 Spring Security 的 AccessDeniedHandler，必须在这里转成 403，
     * 否则会被下面的兜底处理成 500。
     */
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ApiResult<Void> handleAccessDenied(org.springframework.security.access.AccessDeniedException ex) {
        return ApiResult.error(403, "没有访问该操作的权限");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResult<Void> handleValidation(MethodArgumentNotValidException ex) {
        FieldError first = ex.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        String msg = first == null ? "参数校验失败" : first.getField() + " " + first.getDefaultMessage();
        return ApiResult.error(400, msg);
    }

    /**
     * 上传体积超限。这个异常在进入 Controller 之前由 multipart 解析器抛出，
     * 业务层拿不到请求，必须在全局处理，否则用户只看到「服务器内部错误」。
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.OK)
    public ApiResult<Void> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        log.info("上传体积超限: {}", ex.getMessage());
        return ApiResult.error(413, "文件超过单次上传上限，请改用分片上传");
    }

    /**
     * 兜底处理。
     *
     * <p>SSE 长连接需要单独绕开：浏览器刷新或关闭页面时，容器会抛
     * {@code IOException: 你的主机中的软件中止了一个已建立的连接}。
     * 这条请求的响应类型已经是 {@code text/event-stream}，写不回 JSON 错误体，
     * 硬返回 ApiResult 只会触发 {@code No converter for ...} 的二次异常，
     * 让控制台在每次关页面时红一片。这里直接放弃响应，交给容器断开连接。
     */
    /**
     * 路径不存在。
     *
     * <p>Spring 6.1 对未匹配的请求抛 {@code NoResourceFoundException}。如果不单独接住，
     * 它会掉进下面的 {@code Exception} 兜底，把 404 变成 500 —— 表现就是
     * 浏览器直接打开 {@code http://localhost:8080} 看到"服务器内部错误"，误以为服务坏了。
     *
     * <p>这类请求多半是手误或扫描器探测，用 DEBUG 记录，不占用页面缓冲。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiResult<Void> handleNotFound(NoResourceFoundException ex) {
        log.debug("路径不存在: /{}", ex.getResourcePath());
        return ApiResult.error(404, "接口不存在: /" + ex.getResourcePath());
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ApiResult<Void> handleUnknown(Exception ex, HttpServletRequest request, HttpServletResponse response) {
        if (isEventStream(request, response)) {
            return null;
        }
        log.error("unexpected error", ex);
        return ApiResult.error(500, "服务器内部错误");
    }

    private boolean isEventStream(HttpServletRequest request, HttpServletResponse response) {
        String accept = request.getHeader("Accept");
        if (accept != null && accept.contains("text/event-stream")) {
            return true;
        }
        String contentType = response.getContentType();
        return contentType != null && contentType.contains("text/event-stream");
    }
}