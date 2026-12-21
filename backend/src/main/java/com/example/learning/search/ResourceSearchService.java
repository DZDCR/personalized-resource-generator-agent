package com.example.learning.search;

import com.example.learning.resource.dto.response.ResourceSearchItem;
import com.example.learning.resource.dto.response.ResourceSearchResponse;
import com.example.learning.resource.dto.response.ResourceSuggestion;
import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.resource.entity.ResourceEntity.ResourceType;
import com.example.learning.resource.repository.ResourceRepository;
import com.example.learning.search.es.ElasticsearchResourceIndex;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 资源全文检索服务。
 *
 * <p>数据同步采用“业务双写”：资源入库成功后立即更新内存倒排索引；
 * 应用启动时再从数据库全量重建一次，保证重启后索引不丢。
 * 检索、筛选、排序都在索引侧完成，前端只负责传参数和渲染高亮。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResourceSearchService {

    private static final int MAX_CONTENT_CHARS = 20_000;
    private static final int SNIPPET_RADIUS = 60;
    private static final int PREVIEW_CHARS = 120;

    private final ResourceRepository resourceRepository;
    private final ResourceIndex resourceIndex;
    private final ObjectMapper objectMapper;
    private final ElasticsearchResourceIndex elasticsearchIndex;

    /** ES 索引是否落后于数据库；ES 不可用时置真，恢复后全量重建。 */
    private volatile boolean esDirty = true;

    /** 写索引失败待补偿的资源 id；进程内可见，重启后由全量重建兜底。 */
    private final Set<Long> pendingReindex = ConcurrentHashMap.newKeySet();

    /** 索引就绪闸门：重建完成前到达的检索请求等待，避免对外返回空结果。 */
    private final CountDownLatch indexReady = new CountDownLatch(1);

    /**
     * 启动重建提前到 ContextRefreshedEvent：容器刷新完成即重建，
     * 早于应用对外提供服务，避免「端口已通、索引还空」的竞态。
     */
    @EventListener(ContextRefreshedEvent.class)
    public void rebuildOnStartup() {
        rebuild();
    }

    /** 从数据库全量重建索引（进程内倒排索引 + Elasticsearch）。 */
    public void rebuild() {
        try {
            List<SearchDocument> documents = loadAllDocuments();
            resourceIndex.indexAll(documents);
            esDirty = !elasticsearchIndex.rebuild(documents);
            pendingReindex.clear();
            log.info("全文索引重建完成：{} 篇资源", documents.size());
        } catch (Exception e) {
            // 数据库尚未就绪时不阻断启动；后续入库会增量补齐
            log.warn("全文索引启动重建失败，稍后由资源入库增量更新", e);
        } finally {
            // 无论成功失败都放行，避免检索线程被永久阻塞
            indexReady.countDown();
        }
    }

    private List<SearchDocument> loadAllDocuments() {
        return resourceRepository.findAll().stream()
                .map(this::toDocument)
                .filter(Objects::nonNull)
                .toList();
    }

    /** 等待启动重建完成；已就绪时直接返回，无额外开销。 */
    private void awaitIndexReady() {
        if (indexReady.getCount() == 0) {
            return;
        }
        try {
            if (!indexReady.await(30, TimeUnit.SECONDS)) {
                log.warn("等待全文索引就绪超时，先按当前索引提供检索");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 事务感知的双写入口：事务提交后再更新倒排索引，回滚不会留下脏索引。
     *
     * <p>没有活动事务（如测试、初始化脚本）时退化为立即写入。
     */
    public void indexAfterCommit(ResourceEntity entity) {
        if (entity == null || entity.getId() == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    index(entity);
                }
            });
        } else {
            index(entity);
        }
    }

    /** 业务双写入口：数据库已提交（或无需事务）后调用。 */
    public void index(ResourceEntity entity) {
        SearchDocument document = toDocument(entity);
        if (document == null) {
            return;
        }
        try {
            resourceIndex.index(document);
            pendingReindex.remove(entity.getId());
            if (!elasticsearchIndex.index(document)) {
                esDirty = true;
            }
        } catch (Exception e) {
            // 记录失败 id，交给定时补偿；进程重启时还有全量重建兜底
            pendingReindex.add(entity.getId());
            esDirty = true;
            log.warn("资源 {} 写入全文索引失败，已加入待补偿队列", entity.getId(), e);
        }
    }

    /** 补偿：重试写索引失败的文件；仍失败则保留，等待下一轮。 */
    @Scheduled(fixedDelayString = "${app.search.retry-interval-ms:30000}",
            initialDelayString = "${app.search.retry-initial-delay-ms:15000}")
    public void retryPendingIndex() {
        if (pendingReindex.isEmpty()) {
            return;
        }
        for (Long id : pendingReindex.toArray(new Long[0])) {
            try {
                resourceRepository.findById(id).ifPresentOrElse(this::index, () -> pendingReindex.remove(id));
            } catch (Exception e) {
                log.warn("补偿写入全文索引失败 resourceId={}", id, e);
            }
        }
        if (!pendingReindex.isEmpty()) {
            log.warn("仍有 {} 条资源未写入全文索引，等待下次补偿", pendingReindex.size());
        }
    }

    /** ES 不可用期间数据库继续新增资源；恢复后补建 ES 索引。 */
    @Scheduled(fixedDelayString = "${app.search.es-sync-interval-ms:60000}",
            initialDelayString = "${app.search.es-sync-initial-delay-ms:30000}")
    public void syncElasticsearchWhenDirty() {
        if (!esDirty) {
            return;
        }
        try {
            if (!elasticsearchIndex.isAvailable()) {
                return;
            }
            if (elasticsearchIndex.rebuild(loadAllDocuments())) {
                esDirty = false;
                log.info("Elasticsearch 索引已与数据库重新同步");
            }
        } catch (Exception e) {
            log.warn("Elasticsearch 索引补偿同步失败", e);
        }
    }

    /** 对账：库内条数与索引条数不一致时全量重建，保证最终一致。 */
    @Scheduled(fixedDelayString = "${app.search.reconcile-interval-ms:300000}",
            initialDelayString = "${app.search.reconcile-initial-delay-ms:60000}")
    public void reconcileIndex() {
        try {
            long dbCount = resourceRepository.count();
            if (resourceIndex.size() != dbCount) {
                log.warn("全文索引与数据库不一致：索引 {} 条 / 库 {} 条，执行全量重建",
                        resourceIndex.size(), dbCount);
                rebuild();
            }
        } catch (Exception e) {
            log.warn("全文索引对账失败", e);
        }
    }

    /** 当前待补偿条数，便于运维/测试观察。 */
    public int pendingReindexCount() {
        return pendingReindex.size();
    }

    public ResourceSearchResponse search(String keyword, String type, String difficulty,
                                         String sort, String cursor, int size, Long studentId) {
        awaitIndexReady();
        String mode = "latest".equalsIgnoreCase(sort) ? "latest" : "relevance";
        ResourceType typeFilter = parseType(type);
        if (elasticsearchIndex.isAvailable()) {
            try {
                return searchWithElasticsearch(keyword, typeFilter, blankToNull(difficulty),
                        mode, cursor, size, studentId);
            } catch (Exception e) {
                esDirty = true;
                log.warn("Elasticsearch 检索失败，已降级到进程内倒排索引：{}", e.getMessage());
            }
        }

        ResourceIndex.QueryFilter filter = new ResourceIndex.QueryFilter(
                typeFilter, blankToNull(difficulty), studentId);
        List<String> terms = TextTokenizer.distinctTokens(keyword);
        ResourceIndex.Cursor decoded = decodeCursor(cursor, mode);
        ResourceIndex.Page page = resourceIndex.search(terms, filter, mode, decoded, size);

        List<ResourceSearchItem> items = page.hits().stream()
                .map(hit -> toItem(hit, keyword))
                .filter(Objects::nonNull)
                .toList();
        String didYouMean = page.total() == 0 ? closestSuggestion(keyword) : null;
        return new ResourceSearchResponse(
                items,
                page.total(),
                encodeCursor(page.nextCursor(), mode),
                didYouMean,
                page.tookMs(),
                size
        );
    }

    private ResourceSearchResponse searchWithElasticsearch(String keyword, ResourceType type,
                                                            String difficulty, String mode, String cursor,
                                                            int size, Long studentId) {
        int offset = decodeElasticsearchOffset(cursor, mode);
        ElasticsearchResourceIndex.EsPage page = elasticsearchIndex.search(
                keyword, type, difficulty, studentId, mode, offset, size);
        List<String> matchedTerms = TextTokenizer.distinctTokens(keyword);
        List<ResourceSearchItem> items = page.hits().stream()
                .map(hit -> {
                    ResourceEntity entity = resourceRepository.findById(hit.id()).orElse(null);
                    SearchDocument document = toDocument(entity);
                    return document == null ? null
                            : toItem(document, hit.score(), keyword, matchedTerms);
                })
                .filter(Objects::nonNull)
                .toList();
        String nextCursor = offset + size < page.total()
                ? encodeElasticsearchCursor(mode, offset + size) : null;
        String didYouMean = page.total() == 0 ? closestSuggestion(keyword) : null;
        return new ResourceSearchResponse(items, page.total(), nextCursor, didYouMean,
                page.tookMs(), size);
    }

    public List<ResourceSuggestion> suggest(String prefix, int limit) {
        awaitIndexReady();
        return resourceIndex.suggest(prefix, limit).stream()
                .map(item -> new ResourceSuggestion(item.text(), item.count()))
                .toList();
    }

    private ResourceSearchItem toItem(ResourceIndex.SearchHit hit, String keyword) {
        ResourceIndex.IndexedDocument document = resourceIndex.find(hit.id());
        if (document == null) {
            return null;
        }
        SearchDocument searchDocument = new SearchDocument(
                document.id(), document.type(), document.topic(), document.difficulty(),
                document.studentId(), document.createdAt(), document.contentText());
        return toItem(searchDocument, hit.score(), keyword, hit.matchedTerms());
    }

    private ResourceSearchItem toItem(SearchDocument document, double score, String keyword,
                                      List<String> matchedTerms) {
        List<String> needles = SearchHighlighter.mergeNeedles(keyword, matchedTerms);
        String topicHighlight = SearchHighlighter.highlight(document.topic(), needles);
        String snippet;
        if (keyword == null || keyword.isBlank()) {
            String preview = document.contentText() == null ? "" : document.contentText().strip();
            if (preview.length() > PREVIEW_CHARS) {
                preview = preview.substring(0, PREVIEW_CHARS) + "…";
            }
            snippet = SearchHighlighter.highlight(preview, List.of());
        } else {
            snippet = SearchHighlighter.snippet(document.contentText(), keyword, matchedTerms, SNIPPET_RADIUS);
            if (snippet.isBlank()) {
                snippet = topicHighlight;
            }
        }
        return new ResourceSearchItem(
                document.id(),
                document.type(),
                document.topic(),
                topicHighlight,
                snippet,
                document.difficulty(),
                document.createdAt(),
                Math.round(score * 1000) / 1000.0
        );
    }

    private SearchDocument toDocument(ResourceEntity entity) {
        if (entity == null || entity.getId() == null || entity.getTopic() == null) {
            return null;
        }
        String contentText = extractText(entity.getContentJson());
        if (contentText.isBlank()) {
            contentText = entity.getTopic();
        }
        return new SearchDocument(
                entity.getId(),
                entity.getType(),
                entity.getTopic(),
                entity.getDifficulty(),
                entity.getStudentId(),
                entity.getCreatedAt(),
                contentText
        );
    }

    /** 从结构化产物 JSON 中抽取所有文本值，作为可检索正文。 */
    private String extractText(String contentJson) {
        if (contentJson == null || contentJson.isBlank()) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(contentJson);
            // MySQL/H2 的 json 列读取时可能返回「JSON 字符串」而不是 JSON 对象，
            // 此时需要再解析一层，否则片段会把 {"text":"..."} 原样展示出来。
            if (root != null && root.isTextual()) {
                String inner = root.asText();
                if (inner != null && (inner.startsWith("{") || inner.startsWith("["))) {
                    try {
                        root = objectMapper.readTree(inner);
                    } catch (Exception ignored) {
                        return inner.strip();
                    }
                }
            }
            StringBuilder text = new StringBuilder();
            collectText(root, text);
            return text.toString().strip();
        } catch (Exception e) {
            // 不是合法 JSON（历史脏数据）时直接按原文检索
            return contentJson.strip();
        }
    }

    private void collectText(JsonNode node, StringBuilder text) {
        if (node == null || text.length() >= MAX_CONTENT_CHARS) {
            return;
        }
        if (node.isTextual()) {
            text.append(node.asText()).append(' ');
        } else if (node.isNumber() || node.isBoolean()) {
            text.append(node.asText()).append(' ');
        } else if (node.isContainerNode()) {
            node.elements().forEachRemaining(child -> collectText(child, text));
        }
    }

    private String closestSuggestion(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        for (String term : TextTokenizer.distinctTokens(keyword)) {
            String closest = resourceIndex.closestTerm(term);
            if (closest != null && !closest.equalsIgnoreCase(term.trim())) {
                return closest;
            }
        }
        return null;
    }

    private static ResourceType parseType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        try {
            return ResourceType.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String encodeElasticsearchCursor(String mode, int offset) {
        String raw = "es|" + mode + "|" + offset;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static int decodeElasticsearchOffset(String token, String mode) {
        if (token == null || token.isBlank()) {
            return 0;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|");
            if (parts.length == 3 && "es".equals(parts[0]) && mode.equals(parts[1])) {
                return Math.max(0, Integer.parseInt(parts[2]));
            }
        } catch (RuntimeException ignored) {
            // 旧的内存索引游标或非法游标都按第一页处理
        }
        return 0;
    }

    private static String encodeCursor(ResourceIndex.Cursor cursor, String mode) {
        if (cursor == null) {
            return null;
        }
        String raw = mode + "|" + cursor.primary() + "|" + cursor.id();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static ResourceIndex.Cursor decodeCursor(String token, String mode) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|");
            if (parts.length != 3 || !mode.equals(parts[0])) {
                return null;
            }
            return new ResourceIndex.Cursor(Double.parseDouble(parts[1]), Long.parseLong(parts[2]));
        } catch (RuntimeException e) {
            // 非法游标按首页处理，不把参数错误抛给用户
            return null;
        }
    }
}
