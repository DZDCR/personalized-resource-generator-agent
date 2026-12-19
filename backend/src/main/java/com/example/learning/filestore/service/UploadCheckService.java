package com.example.learning.filestore.service;

import com.example.learning.filestore.dto.UploadCheckRequest;
import com.example.learning.filestore.dto.UploadCheckResponse;
import com.example.learning.filestore.entity.UploadFileEntity;
import com.example.learning.filestore.repository.UploadFileRepository;
import com.example.learning.filestore.support.Sha256Support;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 秒传检查编排：
 * <ol>
 *   <li>本人已有同内容且大小一致的已完成记录 → 幂等返回旧记录；</li>
 *   <li>带 challengeId + proof → 先验证随机抽样证明，通过后登记一条共享对象记录；</li>
 *   <li>其余情况找来源记录（SQL 过滤 objectKey 非空、size 必须一致），
 *       签发随机区间挑战让客户端证明自己确实持有该内容。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadCheckService {

    private final UploadFileRepository repository;
    private final UploadFileService uploadFileService;
    private final UploadChallengeService challengeService;
    private final UploadPolicy policy;

    public UploadCheckResponse check(long studentId, UploadCheckRequest request) {
        String sha = Sha256Support.requireValid(request.sha256());
        String fileName = policy.sanitizeFileName(request.fileName());
        policy.validateExtension(fileName);
        long size = request.size();

        // 1. 同一学生同内容：幂等返回旧记录（与 BatchUploadService 口径一致）
        Optional<UploadFileEntity> own = repository
                .findFirstByStudentIdAndSha256AndStatusAndObjectKeyIsNotNullOrderByIdAsc(
                        studentId, sha, UploadFileEntity.UploadStatus.COMPLETED);
        if (own.isPresent()) {
            UploadFileEntity hit = own.get();
            if (hit.getSizeBytes() != null && hit.getSizeBytes() != size) {
                log.warn("秒传 size 不一致(本人记录) studentId={} sha={} reqSize={} storedSize={}",
                        studentId, sha, size, hit.getSizeBytes());
                return UploadCheckResponse.miss();
            }
            return new UploadCheckResponse(true, hit.getId(), hit.getFileName(), hit.getSizeBytes(), null);
        }

        // 2. 第二步：带着挑战证明回来，校验通过后登记共享对象记录
        if (notBlank(request.challengeId()) || notBlank(request.proof())) {
            boolean proofOk = challengeService.verify(
                    studentId, sha, size, request.challengeId(), request.proof());
            if (!proofOk) {
                log.warn("秒传挑战校验失败 studentId={} sha={}", studentId, sha);
                return UploadCheckResponse.miss();
            }
            return uploadFileService
                    .createInstantRecordFromSource(studentId, sha, fileName, request.contentType(), size)
                    .orElseGet(UploadCheckResponse::miss);
        }

        // 3. 第一步：找来源记录并比对 size（SQL 层过滤 objectKey 非空）
        Optional<UploadFileEntity> sourceOpt = repository
                .findFirstBySha256AndStatusAndObjectKeyIsNotNullOrderByIdAsc(
                        sha, UploadFileEntity.UploadStatus.COMPLETED);
        if (sourceOpt.isEmpty()) {
            return UploadCheckResponse.miss();
        }
        UploadFileEntity source = sourceOpt.get();
        if (source.getSizeBytes() == null || source.getSizeBytes() != size) {
            log.warn("秒传 size 不一致(来源记录) sha={} reqSize={} storedSize={}",
                    sha, size, source.getSizeBytes());
            return UploadCheckResponse.miss();
        }

        // 4. 签发随机抽样挑战：期望证明由服务端从真实对象读区间计算
        try {
            UploadCheckResponse.Challenge challenge = challengeService.issue(
                    studentId, sha, size, source.getBucket(), source.getObjectKey());
            return new UploadCheckResponse(false, null, null, null, challenge);
        } catch (RuntimeException ex) {
            log.warn("秒传挑战签发失败（读取对象区间失败），按未命中处理 sha={}: {}", sha, ex.getMessage());
            return UploadCheckResponse.miss();
        }
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}