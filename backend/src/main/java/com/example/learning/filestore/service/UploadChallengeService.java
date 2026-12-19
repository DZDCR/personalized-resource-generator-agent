package com.example.learning.filestore.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import com.example.learning.filestore.dto.UploadCheckResponse;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 秒传随机抽样挑战：防止客户端只报一个哈希就骗取他人已存对象。
 *
 * <p>签发时服务端按随机位置从真实对象读取若干字节段，算出期望证明(proof)；
 * 客户端必须从本地文件读同样区间、按顺序拼接计算 SHA-256 并回传，二者一致才允许秒传。
 * 挑战一次性使用、绑定 studentId/sha256/size，短时过期。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadChallengeService {

    private static final int SAMPLE_COUNT = 3;
    private static final int SAMPLE_BYTES = 32 * 1024;
    private static final long CHALLENGE_TTL_MS = 120_000L;
    private static final int MAX_PENDING = 4096;

    private final RustFsStorageService storageService;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, ChallengeEntry> challenges = new ConcurrentHashMap<>();

    /**
     * 为已存在的对象签发挑战。
     *
     * @throws RuntimeException 读取对象区间失败（调用方按未命中处理）
     */
    public UploadCheckResponse.Challenge issue(long studentId, String sha256, long size,
                                               String bucket, String objectKey) {
        cleanupExpired();
        List<UploadCheckResponse.Sample> samples = pickSamples(size);
        String expectedProof = readProof(bucket, objectKey, samples);
        String challengeId = java.util.UUID.randomUUID().toString();
        challenges.put(challengeId, new ChallengeEntry(studentId, sha256, size, expectedProof,
                System.currentTimeMillis() + CHALLENGE_TTL_MS));
        return new UploadCheckResponse.Challenge(challengeId, "sha256", samples);
    }

    /** 校验客户端回传的 proof；挑战无论成败都只消费一次。 */
    public boolean verify(long studentId, String sha256, long size, String challengeId, String proof) {
        if (challengeId == null || challengeId.isBlank() || proof == null || proof.isBlank()) {
            return false;
        }
        ChallengeEntry entry = challenges.remove(challengeId);
        if (entry == null || entry.expiresAt() < System.currentTimeMillis()) {
            return false;
        }
        if (entry.studentId() != studentId || !entry.sha256().equals(sha256) || entry.size() != size) {
            return false;
        }
        String normalized = proof.trim().toLowerCase(Locale.ROOT);
        return MessageDigest.isEqual(
                entry.expectedProof().getBytes(StandardCharsets.UTF_8),
                normalized.getBytes(StandardCharsets.UTF_8));
    }

    private void cleanupExpired() {
        long now = System.currentTimeMillis();
        challenges.entrySet().removeIf(e -> e.getValue().expiresAt() < now);
        if (challenges.size() >= MAX_PENDING) {
            // 极端情况下只保留最近一半，防止内存被刷爆
            int drop = challenges.size() / 2;
            var iterator = challenges.entrySet().iterator();
            while (iterator.hasNext() && drop-- > 0) {
                iterator.next();
                iterator.remove();
            }
        }
    }

    /** 把文件切成若干段，每段内随机取一个 ≤32KB 的区间；小文件直接全量抽样。 */
    private List<UploadCheckResponse.Sample> pickSamples(long size) {
        if (size <= SAMPLE_BYTES) {
            return List.of(new UploadCheckResponse.Sample(0, (int) size));
        }
        int count = (int) Math.min(SAMPLE_COUNT, Math.max(1, (size + SAMPLE_BYTES - 1) / SAMPLE_BYTES));
        long segment = size / count;
        List<UploadCheckResponse.Sample> samples = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            long segStart = i * segment;
            long segEnd = (i == count - 1) ? size : (i + 1) * segment;
            int length = (int) Math.min(SAMPLE_BYTES, segEnd - segStart);
            long maxOffset = segEnd - length;
            long offset = segStart + (maxOffset > segStart ? random.nextLong(maxOffset - segStart + 1) : 0);
            samples.add(new UploadCheckResponse.Sample(offset, length));
        }
        return samples;
    }

    /** 从真实对象按区间读取并顺序拼接算 SHA-256（客户端证明必须与之一致）。 */
    private String readProof(String bucket, String objectKey, List<UploadCheckResponse.Sample> samples) {
        MessageDigest digest = newSha256();
        byte[] buffer = new byte[16 * 1024];
        for (UploadCheckResponse.Sample sample : samples) {
            long end = sample.offset() + sample.length() - 1;
            try (InputStream in = storageService.openObject(
                    bucket, objectKey, "bytes=" + sample.offset() + "-" + end)) {
                int remaining = sample.length();
                while (remaining > 0) {
                    int read = in.read(buffer, 0, Math.min(buffer.length, remaining));
                    if (read < 0) {
                        throw new IllegalStateException("对象区间读取不足: " + objectKey);
                    }
                    digest.update(buffer, 0, read);
                    remaining -= read;
                }
            } catch (IOException ex) {
                throw new IllegalStateException("读取对象区间失败: " + objectKey, ex);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private record ChallengeEntry(long studentId, String sha256, long size,
                                  String expectedProof, long expiresAt) {
    }
}