package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.config.UploadProperties;
import com.example.learning.filestore.support.Hmac;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/**
 * 上传凭证签发与校验（无状态 HMAC，不依赖会话）。
 *
 * 格式：v1.{studentId}.{expEpochSecond}.{base64url(HMAC-SHA256)}
 * 该凭证只证明「某学生获得了在有效期内上传的许可」，
 * 真正的权限校验发生在 tusd pre-create hook 回调时。
 */
@Service
@RequiredArgsConstructor
public class UploadTokenService {

    private static final String VERSION = "v1";

    private final UploadProperties properties;

    public IssuedToken issue(Long studentId) {
        Instant expiresAt = Instant.now().plus(Duration.ofMinutes(properties.getSecurity().getTokenTtlMinutes()));
        String payload = VERSION + "." + studentId + "." + expiresAt.getEpochSecond();
        return new IssuedToken(payload + "." + Hmac.base64Url(payload, signingKey()), expiresAt);
    }

    /**
     * 校验凭证并返回 studentId。
     *
     * @throws BizException 401 凭证非法/过期
     */
    public long verify(String token) {
        if (token == null || token.isBlank()) {
            throw new BizException(401, "缺少上传凭证");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 4 || !VERSION.equals(parts[0])) {
            throw new BizException(401, "上传凭证格式错误");
        }
        long studentId;
        long expiresAt;
        try {
            studentId = Long.parseLong(parts[1]);
            expiresAt = Long.parseLong(parts[2]);
        } catch (NumberFormatException ex) {
            throw new BizException(401, "上传凭证格式错误");
        }
        if (Instant.now().getEpochSecond() > expiresAt) {
            throw new BizException(401, "上传凭证已过期，请重新获取");
        }
        if (!Hmac.matches(Hmac.base64Url(parts[0] + "." + parts[1] + "." + parts[2], signingKey()), parts[3])) {
            throw new BizException(401, "上传凭证签名无效");
        }
        return studentId;
    }

    private String signingKey() {
        return properties.getSecurity().getSigningKey();
    }

    public record IssuedToken(String token, Instant expiresAt) {
    }
}