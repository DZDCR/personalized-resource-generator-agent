package com.example.learning.filestore.support;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;

/**
 * HMAC-SHA256 签名与常量时间比对。
 *
 * <p>会话 Cookie 与上传凭证原本各写一套 Mac/SecretKeySpec/MessageDigest，
 * 算法换一次就得改两处。这里只保留「用密钥签一段文本」这一件事，
 * 具体签什么、有效期多长仍由调用方决定。
 */
public final class Hmac {

    private static final String ALGORITHM = "HmacSHA256";
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private Hmac() {
    }

    /** 十六进制签名，用于 Cookie 这类只允许 ASCII 可见字符的场景。 */
    public static String hex(String payload, String key) {
        return HexFormat.of().formatHex(raw(payload, key));
    }

    /** Base64URL 签名（无填充），用于上传凭证。 */
    public static String base64Url(String payload, String key) {
        return BASE64_URL.encodeToString(raw(payload, key));
    }

    /** 常量时间比对，避免用响应时间差逐字节猜签名。 */
    public static boolean matches(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] raw(String payload, String key) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            // 密钥配置错误属于服务端问题，不能退化成「校验通过」
            throw new IllegalStateException("HMAC 签名失败，请检查 app.upload.security.signing-key", ex);
        }
    }
}