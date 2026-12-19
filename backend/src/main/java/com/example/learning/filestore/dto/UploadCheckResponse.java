package com.example.learning.filestore.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 秒传检查结果。
 *
 * <p>hit=true 表示服务端已为当前学生登记（或幂等返回）记录，文件直接出现在已上传列表；
 * challenge 非空表示需要客户端对抽样区间计算 proof 后再次调用 /check。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UploadCheckResponse(
        boolean hit,
        Long fileId,
        String fileName,
        Long sizeBytes,
        Challenge challenge
) {

    public static UploadCheckResponse miss() {
        return new UploadCheckResponse(false, null, null, null, null);
    }

    public static UploadCheckResponse challenge(Challenge challenge) {
        return new UploadCheckResponse(false, null, null, null, challenge);
    }

    /** 随机抽样挑战：samples 为文件内的字节区间，proof = 按顺序拼接这些区间的 SHA-256。 */
    public record Challenge(String challengeId, String algorithm, List<Sample> samples) {
    }

    public record Sample(long offset, int length) {
    }
}