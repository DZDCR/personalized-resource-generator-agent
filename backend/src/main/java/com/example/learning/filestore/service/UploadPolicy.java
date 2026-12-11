package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.config.UploadProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 文件名与扩展名的统一规则，tus 分片与批量直传共用。
 *
 * <p>这两个方法原本挂在 {@code UploadFileService} 上，批量服务为了调它们不得不
 * 依赖整个上传服务（连带 repository、storage）。抽成独立组件后，两条链路只共享
 * 规则本身，不再共享实现。
 */
@Component
@RequiredArgsConstructor
public class UploadPolicy {

    private static final int MAX_FILE_NAME_LENGTH = 255;
    /** 控制字符（含换行、NUL）会破坏 Content-Disposition 与日志，一律剔除。 */
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cntrl}]");

    private final UploadProperties properties;

    /**
     * 只保留最后一段文件名，去掉路径、控制字符与首尾空白。
     *
     * <p>客户端可能传 {@code ../../etc/passwd} 或带反斜杠的 Windows 路径，
     * 落库与响应头都只该看到纯文件名。
     */
    public String sanitizeFileName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BizException(400, "缺少文件名");
        }
        String name = raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = CONTROL_CHARS.matcher(name).replaceAll("").trim();
        if (name.isEmpty()) {
            throw new BizException(400, "文件名非法");
        }
        return name.length() > MAX_FILE_NAME_LENGTH ? name.substring(0, MAX_FILE_NAME_LENGTH) : name;
    }

    /** 扩展名必须在白名单内（小写、不含点）。 */
    public void validateExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            throw new BizException(415, "无法识别文件类型，文件名需包含扩展名");
        }
        String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!properties.getSecurity().getAllowedExtensions().contains(ext)) {
            throw new BizException(415, "不支持的文件类型: " + ext);
        }
    }

    /** 白名单本身，供 /api/upload/config 下发给前端做前置校验。 */
    public List<String> allowedExtensions() {
        return properties.getSecurity().getAllowedExtensions();
    }
}