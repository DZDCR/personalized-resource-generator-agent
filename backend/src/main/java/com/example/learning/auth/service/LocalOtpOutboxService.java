package com.example.learning.auth.service;

import com.example.learning.auth.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Instant;

/**
 * 本地验证码发件箱：把验证码追加到本机文件，替代真实邮件/短信网关。
 *
 * <p>仅在 {@code app.auth.otp.delivery=LOCAL} 时由 {@link VerificationCodeService} 调用。
 * 与 dev-mode 无关：即使 dev-mode=false，本机也能从该文件取到验证码。
 * 生产部署应切换为 GATEWAY，不再生成本地文件。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LocalOtpOutboxService {

    private static final String FILE_NAME = "otp-outbox.log";

    private final AuthProperties properties;

    public synchronized void deliver(String channel, String target, String scene, String code, Instant expiresAt) {
        Path dir = Paths.get(properties.getOtp().getLocalOutboxDir());
        try {
            Files.createDirectories(dir);
            String line = String.format("%s channel=%s scene=%s target=%s code=%s expiresAt=%s%n",
                    Instant.now(), channel, scene, target, code, expiresAt);
            Files.writeString(dir.resolve(FILE_NAME), line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warn("写入本地验证码发件箱失败：dir={} error={}", dir, e.getMessage());
        }
    }
}
