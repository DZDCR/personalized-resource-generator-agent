package com.example.learning.filestore.controller;

import com.example.learning.filestore.config.UploadProperties;
import com.example.learning.filestore.dto.TusdHookRequest;
import com.example.learning.filestore.dto.TusdHookResponse;
import com.example.learning.filestore.service.UploadHookService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * tusd HTTP Hook 回调入口（仅内网可达，由 tusd 调用）。
 *
 * <p>共享密钥鉴权：tusd 通过 {@code -hooks-http} URL 上的 {@code ?secret=} 参数
 * 或 {@code X-Hook-Secret} 请求头携带与 {@code app.upload.security.hook-secret}
 * 相同的密钥，用常量时间比较校验，不匹配直接 401，避免任意内网主机伪造 hook
 * 把别人的对象/记录改成 COMPLETED。
 *
 * 注意：这里不能用 ApiResult 包装，tusd 只认识自己的 HookResponse 结构。
 * pre-create 返回 200 + RejectUpload 拒绝；post-* 失败返回 5xx 让 tusd 重试。
 */
@Slf4j
@RestController
@RequestMapping("/api/upload/hooks")
@RequiredArgsConstructor
public class UploadHookController {

    private final UploadHookService uploadHookService;
    private final UploadProperties properties;

    @PostMapping
    public ResponseEntity<TusdHookResponse> handle(
            @RequestBody TusdHookRequest request,
            @RequestHeader(value = "X-Hook-Secret", required = false) String headerSecret,
            @RequestParam(value = "secret", required = false) String querySecret) {
        if (!authorized(headerSecret, querySecret)) {
            log.warn("拒绝未授权的 tusd hook 请求 type={}",
                    request == null ? null : request.getType());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String type = request.getType() == null ? "" : request.getType();
        try {
            return switch (type) {
                case "pre-create" -> ResponseEntity.ok(uploadHookService.preCreate(request));
                case "post-create" -> {
                    uploadHookService.postCreate(request);
                    yield ResponseEntity.ok(TusdHookResponse.ok());
                }
                case "post-finish" -> {
                    uploadHookService.postFinish(request);
                    yield ResponseEntity.ok(TusdHookResponse.ok());
                }
                case "post-terminate" -> {
                    uploadHookService.postTerminate(request);
                    yield ResponseEntity.ok(TusdHookResponse.ok());
                }
                default -> {
                    log.debug("忽略未订阅的 tusd hook: {}", type);
                    yield ResponseEntity.ok(TusdHookResponse.ok());
                }
            };
        } catch (Exception ex) {
            if ("pre-create".equals(type)) {
                log.error("pre-create 校验失败", ex);
                return ResponseEntity.ok(TusdHookResponse.reject(500, "上传校验失败，请稍后重试"));
            }
            // 其余事件交给 tusd 重试（默认 3 次，指数退避）
            log.error("tusd hook 处理失败 type={}", type, ex);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(TusdHookResponse.ok());
        }
    }

    /** 未配置密钥时一律拒绝，避免配置缺失导致接口裸奔。 */
    private boolean authorized(String headerSecret, String querySecret) {
        String expected = properties.getSecurity().getHookSecret();
        if (expected == null || expected.isBlank()) {
            return false;
        }
        String supplied = headerSecret != null && !headerSecret.isBlank() ? headerSecret : querySecret;
        if (supplied == null || supplied.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }
}