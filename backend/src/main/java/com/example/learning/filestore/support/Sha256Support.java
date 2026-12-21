package com.example.learning.filestore.support;

import com.example.learning.common.BizException;

import java.util.Locale;

/** 上传内容 SHA-256 的格式校验与归一化。 */
public final class Sha256Support {

    private Sha256Support() {
    }

    /** 归一化为 64 位小写十六进制；格式非法抛 400。 */
    public static String requireValid(String raw) {
        String normalized = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new BizException(400, "sha256 必须为 64 位十六进制");
        }
        return normalized;
    }

    /** 清洗已有值：空或格式非法返回 null。 */
    public static String normalizeOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return normalized.matches("[0-9a-f]{64}") ? normalized : null;
    }
}