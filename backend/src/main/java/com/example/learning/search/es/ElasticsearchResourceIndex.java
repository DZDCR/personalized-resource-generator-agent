package com.example.learning.search.es;

import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import com.example.learning.resource.entity.ResourceEntity.ResourceType;
import com.example.learning.search.SearchDocument;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Elasticsearch 资源索引适配层。
 *
 * <p>索引只保存检索所需的最小字段；高亮与详情仍由业务层结合数据库实体生成，
 * 这样搜索、筛选、分页由 ES 负责，业务字段格式和前端展示保持原样。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ElasticsearchResourceIndex {

    private static final long RETRY_COOLDOWN_MS = 30_000L;

    private final ElasticsearchOperations operations;

    @Value("${app.search.elasticsearch-enabled:true}")
    private boolean enabled;

    private final AtomicBoolean available = new AtomicBoolean(false);
    private final AtomicLong lastAvailabilityAttempt = new AtomicLong(0L);

    public record EsHit(long id, double score) {
    }

    public record EsPage(List<EsHit> hits, long total, long tookMs) {
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * ES 可用性检查带 30 秒冷却：ES 未启动时每次检索都连接会拖慢请求。
     */
    public boolean isAvailable() {
        if (!enabled) {
            return false;
        }
        if (available.get()) {
            return true;
        }
        long now = System.currentTimeMillis();
        long last = lastAvailabilityAttempt.get();
        if (now - last < RETRY_COOLDOWN_MS) {
            return false;
        }
        if (!lastAvailabilityAttempt.compareAndSet(last, now)) {
            return false;
        }
        return ensureIndex();
    }

    public boolean ensureIndex() {
        if (!enabled) {
            return false;
        }
        try {
            IndexOperations indexOps = operations.indexOps(ResourceSearchDocument.class);
            if (!indexOps.exists()) {
                indexOps.createWithMapping();
                log.info("Elasticsearch 索引 learning_resources 已创建");
            }
            available.set(true);
            return true;
        } catch (Exception e) {
            available.set(false);
            log.warn("Elasticsearch 暂不可用，检索降级到进程内倒排索引：{}", e.getMessage());
            return false;
        }
    }

    /** 全量重建 ES 索引；重建前清空旧文档，避免残留已删除资源。 */
    public boolean rebuild(List<SearchDocument> documents) {
        if (!isAvailable()) {
            return false;
        }
        try {
            NativeQuery matchAll = NativeQuery.builder()
                    .withQuery(q -> q.matchAll(m -> m))
                    .withPageable(PageRequest.of(0, 1))
                    .build();
            operations.delete(matchAll, ResourceSearchDocument.class);
            if (documents != null && !documents.isEmpty()) {
                operations.save(documents.stream().map(this::toResourceDocument).toList());
            }
            operations.indexOps(ResourceSearchDocument.class).refresh();
            log.info("Elasticsearch 资源索引重建完成：{} 篇", documents == null ? 0 : documents.size());
            return true;
        } catch (Exception e) {
            available.set(false);
            log.warn("Elasticsearch 索引重建失败，继续使用进程内索引：{}", e.getMessage());
            return false;
        }
    }

    public boolean index(SearchDocument document) {
        if (document == null || !isAvailable()) {
            return false;
        }
        try {
            operations.save(toResourceDocument(document));
            // 单条资源写入后立即刷新，保证生成后马上能检索到；资源生成不是高频写路径
            operations.indexOps(ResourceSearchDocument.class).refresh();
            return true;
        } catch (Exception e) {
            available.set(false);
            log.warn("资源 {} 写入 Elasticsearch 失败，已降级到进程内索引：{}",
                    document.id(), e.getMessage());
            return false;
        }
    }

    public boolean delete(long id) {
        if (!isAvailable()) {
            return false;
        }
        try {
            operations.delete(String.valueOf(id), ResourceSearchDocument.class);
            return true;
        } catch (Exception e) {
            available.set(false);
            log.warn("资源 {} 删除 Elasticsearch 索引失败：{}", id, e.getMessage());
            return false;
        }
    }

    /**
     * 执行检索。返回的 id/score 由业务层回查数据库实体并生成高亮片段。
     *
     * @param offset 本次检索的偏移量（由业务层游标解码）
     */
    public EsPage search(String keyword, ResourceType type, String difficulty, Long studentId,
                         String mode, int offset, int size) {
        long started = System.nanoTime();
        try {
            Query query = buildQuery(keyword, type, difficulty, studentId);
            NativeQueryBuilder builder = NativeQuery.builder()
                    .withQuery(query)
                    .withTrackTotalHits(true)
                    .withPageable(PageRequest.of(Math.max(0, offset) / Math.max(1, size), size));
            if ("latest".equals(mode)) {
                builder.withSort(SortOptions.of(s -> s.field(f -> f.field("createdAt").order(SortOrder.Desc))),
                        SortOptions.of(s -> s.field(f -> f.field("id").order(SortOrder.Desc))));
            }
            NativeQuery nativeQuery = builder.build();
            SearchHits<ResourceSearchDocument> hits = operations.search(nativeQuery, ResourceSearchDocument.class);
            List<EsHit> result = new ArrayList<>(hits.getSearchHits().size());
            for (org.springframework.data.elasticsearch.core.SearchHit<ResourceSearchDocument> hit : hits.getSearchHits()) {
                ResourceSearchDocument document = hit.getContent();
                if (document != null && document.getId() != null) {
                    result.add(new EsHit(document.getId(), hit.getScore()));
                }
            }
            return new EsPage(result, hits.getTotalHits(),
                    (System.nanoTime() - started) / 1_000_000);
        } catch (Exception e) {
            available.set(false);
            throw e;
        }
    }

    private Query buildQuery(String keyword, ResourceType type, String difficulty, Long studentId) {
        return Query.of(query -> query.bool(bool -> {
            if (StringUtils.hasText(keyword)) {
                bool.must(must -> must.multiMatch(multi -> multi
                        .query(keyword.trim())
                        .fields("topic^3", "content")));
            } else {
                bool.must(must -> must.matchAll(all -> all));
            }
            if (type != null) {
                bool.filter(filter -> filter.term(term -> term.field("type").value(type.name())));
            }
            if (StringUtils.hasText(difficulty)) {
                bool.filter(filter -> filter.term(term -> term.field("difficulty").value(difficulty.trim())));
            }
            if (studentId != null) {
                // 与进程内索引一致：公共资源（studentId 为空）和本人资源均可见
                bool.filter(filter -> filter.bool(visible -> visible
                        .should(should -> should.term(term -> term.field("studentId").value(studentId)))
                        .should(should -> should.bool(publicOnly -> publicOnly
                                .mustNot(not -> not.exists(exists -> exists.field("studentId")))))));
            }
            return bool;
        }));
    }

    private ResourceSearchDocument toResourceDocument(SearchDocument document) {
        ResourceSearchDocument result = new ResourceSearchDocument();
        result.setId(document.id());
        result.setTopic(document.topic());
        result.setType(document.type() == null ? null : document.type().name());
        result.setDifficulty(document.difficulty());
        result.setStudentId(document.studentId());
        result.setCreatedAt(document.createdAt());
        result.setContent(document.contentText());
        return result;
    }
}
