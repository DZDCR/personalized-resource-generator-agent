package com.example.learning.filestore.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * 秒传检查请求（两步走）。
 *
 * <p>第一步只带 sha256/fileName/size/contentType：命中候选来源时服务端返回随机抽样挑战；
 * 第二步在同样字段之外带上 challengeId + proof（客户端对抽样区间计算的 SHA-256）。
 */
public record UploadCheckRequest(
        @NotBlank String sha256,
        @NotBlank String fileName,
        @Positive long size,
        String contentType,
        String challengeId,
        String proof
) {
}