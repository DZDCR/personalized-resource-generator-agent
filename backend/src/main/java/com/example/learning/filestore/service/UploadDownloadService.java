package com.example.learning.filestore.service;

import com.example.learning.common.BizException;
import com.example.learning.filestore.entity.UploadFileEntity;
import com.example.learning.filestore.support.RangeHeader;
import com.example.learning.filestore.support.RangeNotSatisfiableException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.InputStream;

/**
 * 下载路径：Range 归一化、If-Range 校验、对象流打开。
 *
 * <p>和列表/删除分开，是因为这里的关注点是「HTTP 传输语义」，而那边是「记录状态」。
 * 前者改一次要重读 RFC，后者改一次要重读状态机，混在一个类里容易互相牵连。
 */
@Service
@RequiredArgsConstructor
public class UploadDownloadService {

    private final UploadFileService uploadFileService;
    private final RustFsStorageService storageService;

    /**
     * 打开下载流，支持 Range 与断点续传。
     *
     * <p>Range 先经 {@link RangeHeader} 归一化：不支持的形态降级成无 Range，越界抛 416。
     * If-Range 不匹配时必须回全量，否则客户端会把新文件的片段拼在旧文件后面，
     * 得到大小正确但内容损坏的文件。
     */
    public DownloadPayload openDownload(Long id, Long studentId, String rangeHeader, String ifRange) {
        UploadFileEntity entity = uploadFileService.get(id, studentId);
        requireCompleted(entity);

        Long totalSize = entity.getSizeBytes();
        String knownEtag = null;
        boolean hasIfRange = ifRange != null && !ifRange.isBlank();
        // 只有需要拿 ETag（If-Range）或大小未知时才 HEAD；普通下载不为这点元数据多一次往返
        if (hasIfRange || totalSize == null) {
            HeadObjectResponse head = storageService.headObject(entity.getBucket(), entity.getObjectKey());
            if (head.contentLength() != null) {
                totalSize = head.contentLength();
            }
            knownEtag = head.eTag();
        }

        // If-Range 不匹配时把 range 置空 = 回全量 200，客户端会重头下载
        boolean allowRange = !hasIfRange || RangeHeader.ifRangeMatches(ifRange, knownEtag);
        RangeHeader.Range range = allowRange ? RangeHeader.parse(rangeHeader, totalSize) : null;

        String s3Range = range == null ? null : range.toHeaderValue();
        ResponseInputStream<GetObjectResponse> stream;
        try {
            stream = storageService.openObject(entity.getBucket(), entity.getObjectKey(), s3Range);
        } catch (S3Exception ex) {
            if (ex.statusCode() == 416) {
                throw new RangeNotSatisfiableException(totalSize);
            }
            throw ex;
        }
        GetObjectResponse meta = stream.response();
        boolean partial = meta.contentRange() != null && !meta.contentRange().isBlank();
        long contentLength = meta.contentLength() != null
                ? meta.contentLength()
                : (totalSize == null ? 0L : totalSize);
        String contentRange = meta.contentRange() != null
                ? meta.contentRange()
                : (range == null || totalSize == null ? null : range.toContentRange(totalSize));
        String eTag = meta.eTag() != null ? meta.eTag() : knownEtag;
        return new DownloadPayload(entity, stream, partial, contentLength, contentRange, eTag);
    }

    /**
     * 只取下载所需的元数据，用于 HEAD 请求。
     *
     * <p>下载器与浏览器的「续传探测」都先发 HEAD。若按 GET 处理，会为一次不传数据
     * 的请求白开一条 S3 流——并发下载时白白占掉一半连接。
     */
    public DownloadStat statDownload(Long id, Long studentId) {
        UploadFileEntity entity = uploadFileService.get(id, studentId);
        requireCompleted(entity);
        HeadObjectResponse head = storageService.headObject(entity.getBucket(), entity.getObjectKey());
        long size = head.contentLength() != null
                ? head.contentLength()
                : (entity.getSizeBytes() == null ? 0L : entity.getSizeBytes());
        return new DownloadStat(entity, size, head.eTag());
    }

    private void requireCompleted(UploadFileEntity entity) {
        if (entity.getStatus() != UploadFileEntity.UploadStatus.COMPLETED || entity.getObjectKey() == null) {
            throw new BizException(409, "文件尚未上传完成，无法下载");
        }
    }

    /**
     * 下载载荷：实体 + RustFS 对象流 + 组装 200/206 响应所需的元信息。
     *
     * @param partial       是否为范围请求（S3 回带了 Content-Range）
     * @param contentLength 本次响应的字节数（范围请求时是一段，不是整个文件）
     * @param contentRange  S3 回传的 Content-Range，形如 {@code bytes 0-1023/5000}
     * @param eTag          对象 ETag，用于浏览器缓存协商
     */
    public record DownloadPayload(
            UploadFileEntity file,
            InputStream stream,
            boolean partial,
            long contentLength,
            String contentRange,
            String eTag
    ) {
    }

    /**
     * HEAD 请求的元数据。
     *
     * @param totalSize 对象总字节数，作为 {@code Content-Length} 回给客户端
     * @param eTag      对象 ETag，客户端据此发起 {@code If-Range} 续传
     */
    public record DownloadStat(UploadFileEntity file, long totalSize, String eTag) {
    }
}