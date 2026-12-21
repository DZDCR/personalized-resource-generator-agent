package com.example.learning.search;

import com.example.learning.resource.entity.ResourceEntity.ResourceType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * 进程内倒排索引。
 *
 * <p>对应讲座里“词 → 文档链表”的倒排表：{@code postings[term][docId] = 词频}。
 * 排序使用 BM25（k1=1.2, b=0.75），主题字段权重 2，正文权重 1；
 * 翻页使用 search_after 游标（上一页最后一条的 score / createdAt + id），
 * 不做 from + size 的深分页。索引写入与查询分别持读写锁，读多写少。
 */
@Component
public class ResourceIndex {

    private static final double K1 = 1.2;
    private static final double B = 0.75;
    private static final double TITLE_BOOST = 2.0;
    private static final double EPS = 1e-9;
    private static final int MAX_PAGE_SIZE = 50;

    /**
     * 业务加权：本人资源系数，默认 1.0（不改动原有排序）。
     * 例如设为 1.5 时，命中同一关键词的本人的资源得分放大 50%。
     */
    @Value("${app.search.boost.student:1.0}")
    private double studentBoost = 1.0;

    /** 业务加权：新近度强度，默认 0（关闭）；>0 时越新的资源加分越多。 */
    @Value("${app.search.boost.recency-weight:0.0}")
    private double recencyWeight = 0.0;

    /** 新近度半衰期（天），默认 30 天。 */
    @Value("${app.search.boost.recency-half-life-days:30.0}")
    private double recencyHalfLifeDays = 30.0;

    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<Long, IndexedDocument> documents = new HashMap<>();
    private final Map<String, Map<Long, Double>> postings = new HashMap<>();
    private double totalLength = 0;

    public record IndexedDocument(
            long id,
            ResourceType type,
            String topic,
            String difficulty,
            Long studentId,
            Instant createdAt,
            String contentText,
            Map<String, Double> termFrequencies,
            double length
    ) {
    }

    public record SearchHit(long id, double score, Instant createdAt, List<String> matchedTerms) {
    }

    public record QueryFilter(ResourceType type, String difficulty, Long studentId) {
    }

    /** 游标：relevance 模式下 primary 是 BM25 分数，latest 模式下是创建时间毫秒值。 */
    public record Cursor(double primary, long id) {
    }

    public record Page(List<SearchHit> hits, long total, Cursor nextCursor, long tookMs) {
    }

    public record Suggestion(String text, int count) {
    }

    /** 写入 / 覆盖一篇文档（业务双写：数据库成功后调用）。 */
    public void index(SearchDocument document) {
        IndexedDocument indexed = build(document);
        lock.writeLock().lock();
        try {
            removeLocked(document.id());
            addLocked(indexed);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** 全量重建，启动时或运维手动刷新使用。 */
    public void indexAll(List<SearchDocument> documents) {
        lock.writeLock().lock();
        try {
            this.documents.clear();
            this.postings.clear();
            this.totalLength = 0;
            for (SearchDocument document : documents) {
                addLocked(build(document));
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    public void remove(long id) {
        lock.writeLock().lock();
        try {
            removeLocked(id);
        } finally {
            lock.writeLock().unlock();
        }
    }

    public int size() {
        lock.readLock().lock();
        try {
            return documents.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    /** 读取文档快照，供搜索结果拼装高亮片段。 */
    public IndexedDocument find(long id) {
        lock.readLock().lock();
        try {
            return documents.get(id);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 倒排检索。
     *
     * @param queryTerms 已分词的查询词项；为空表示匹配全部（仅按筛选条件）
     * @param filter     分类 / 难度 / 学生过滤，对应 ES 的 filter 子句
     * @param sortMode   relevance（BM25）或 latest（创建时间倒序）
     * @param cursor     上一页最后一条的游标；首页传 null
     */
    public Page search(List<String> queryTerms, QueryFilter filter, String sortMode, Cursor cursor, int size) {
        int limit = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        String mode = "latest".equalsIgnoreCase(sortMode) ? "latest" : "relevance";
        long startNanos = System.nanoTime();

        lock.readLock().lock();
        try {
            boolean matchAll = queryTerms == null || queryTerms.isEmpty();
            List<String> terms = matchAll ? List.of() : expandTerms(queryTerms);
            Map<Long, Double> scores = new HashMap<>();
            Map<Long, List<String>> matched = new HashMap<>();

            if (matchAll) {
                for (IndexedDocument document : documents.values()) {
                    if (matches(document, filter)) {
                        scores.put(document.id(), 1.0);
                        matched.put(document.id(), List.of());
                    }
                }
            } else if (!terms.isEmpty()) {
                double averageLength = averageLength();
                for (String term : terms) {
                    Map<Long, Double> posting = postings.get(term);
                    if (posting == null || posting.isEmpty()) {
                        continue;
                    }
                    double idf = inverseDocumentFrequency(posting.size());
                    for (Map.Entry<Long, Double> entry : posting.entrySet()) {
                        IndexedDocument document = documents.get(entry.getKey());
                        if (document == null || !matches(document, filter)) {
                            continue;
                        }
                        double tf = entry.getValue();
                        double denominator = tf + K1 * (1 - B + B * document.length() / averageLength);
                        double gain = idf * (tf * (K1 + 1)) / denominator;
                        scores.merge(document.id(), gain, Double::sum);
                        matched.computeIfAbsent(document.id(), key -> new ArrayList<>()).add(term);
                    }
                }
            }

            // 业务加权在 BM25 之后叠加，默认系数为 1.0 / 强度 0，保持原有排序
            if (!scores.isEmpty()) {
                scores.replaceAll((id, score) -> score * businessBoost(documents.get(id), filter));
            }

            long total = scores.size();
            List<SearchHit> hits = new ArrayList<>(scores.size());
            for (Map.Entry<Long, Double> entry : scores.entrySet()) {
                IndexedDocument document = documents.get(entry.getKey());
                if (document == null) {
                    continue;
                }
                hits.add(new SearchHit(
                        document.id(),
                        entry.getValue(),
                        document.createdAt(),
                        List.copyOf(matched.getOrDefault(document.id(), List.of()))
                ));
            }
            hits.sort(comparator(mode));

            List<SearchHit> afterCursor = new ArrayList<>(hits.size());
            for (SearchHit hit : hits) {
                if (cursor == null || isAfter(hit, cursor, mode)) {
                    afterCursor.add(hit);
                }
            }

            int end = Math.min(limit, afterCursor.size());
            List<SearchHit> page = new ArrayList<>(afterCursor.subList(0, end));
            Cursor nextCursor = afterCursor.size() > limit && !page.isEmpty()
                    ? cursorOf(page.get(page.size() - 1), mode)
                    : null;
            long tookMs = (System.nanoTime() - startNanos) / 1_000_000;
            return new Page(page, total, nextCursor, tookMs);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 业务加权因子：本人资源 × 新近度衰减。
     * 两项均为 1.0 时返回 1.0，等价于纯 BM25。
     */
    private double businessBoost(IndexedDocument document, QueryFilter filter) {
        if (document == null) {
            return 1.0;
        }
        double boost = 1.0;
        if (filter != null && filter.studentId() != null
                && filter.studentId().equals(document.studentId())) {
            boost *= studentBoost;
        }
        if (recencyWeight > 0 && document.createdAt() != null) {
            double ageDays = Duration.between(document.createdAt(), Instant.now()).toMillis() / 86_400_000.0;
            double decay = Math.exp(-Math.max(0, ageDays) / Math.max(1e-6, recencyHalfLifeDays));
            boost *= 1.0 + recencyWeight * decay;
        }
        return boost;
    }

    /** 供单元测试/运行期调参使用；不影响 Spring 注入的配置。 */
    void configureBusinessBoost(double studentBoost, double recencyWeight, double recencyHalfLifeDays) {
        this.studentBoost = studentBoost;
        this.recencyWeight = recencyWeight;
        this.recencyHalfLifeDays = recencyHalfLifeDays;
    }

    /** 下拉联想：优先返回命中的资源主题，其次返回词项（近似 completion suggester）。 */
    public List<Suggestion> suggest(String prefix, int max) {
        String query = normalize(prefix);
        if (query.isEmpty()) {
            return List.of();
        }
        int limit = Math.max(1, Math.min(max, 20));
        lock.readLock().lock();
        try {
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (IndexedDocument document : documents.values()) {
                String topic = document.topic();
                if (topic != null && normalize(topic).contains(query)) {
                    counts.merge(topic, 1, Integer::sum);
                }
            }
            postings.entrySet().stream()
                    .filter(entry -> entry.getKey().startsWith(query)
                            || (query.length() > 1 && entry.getKey().contains(query)))
                    .sorted((left, right) -> Integer.compare(right.getValue().size(), left.getValue().size()))
                    .forEach(entry -> counts.putIfAbsent(entry.getKey(), entry.getValue().size()));

            return counts.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                            .thenComparing(entry -> entry.getKey().length())
                            .thenComparing(Map.Entry::getKey))
                    .limit(limit)
                    .map(entry -> new Suggestion(entry.getKey(), entry.getValue()))
                    .toList();
        } finally {
            lock.readLock().unlock();
        }
    }

    /** 拼写纠错：零结果时找索引里最接近的词项（对应 term suggester 的简化版）。 */
    public String closestTerm(String target) {
        String query = normalize(target);
        if (query.isEmpty()) {
            return null;
        }
        lock.readLock().lock();
        try {
            if (postings.containsKey(query)) {
                return query;
            }
            int threshold = Math.max(1, query.length() / 3);
            String best = null;
            int bestDistance = Integer.MAX_VALUE;
            int bestFrequency = -1;
            for (Map.Entry<String, Map<Long, Double>> entry : postings.entrySet()) {
                String term = entry.getKey();
                if (Math.abs(term.length() - query.length()) > threshold + 1) {
                    continue;
                }
                int distance = levenshtein(term, query);
                int frequency = entry.getValue().size();
                if (distance < bestDistance || (distance == bestDistance && frequency > bestFrequency)) {
                    bestDistance = distance;
                    bestFrequency = frequency;
                    best = term;
                }
            }
            return bestDistance <= threshold ? best : null;
        } finally {
            lock.readLock().unlock();
        }
    }

    private IndexedDocument build(SearchDocument document) {
        Map<String, Double> frequencies = new HashMap<>();
        addTokens(frequencies, document.topic(), TITLE_BOOST);
        addTokens(frequencies, document.contentText(), 1.0);
        if (document.type() != null) {
            addTokens(frequencies, document.type().name(), 1.0);
        }
        addTokens(frequencies, document.difficulty(), 1.0);
        double length = frequencies.values().stream().mapToDouble(Double::doubleValue).sum();
        return new IndexedDocument(
                document.id(),
                document.type(),
                document.topic(),
                document.difficulty(),
                document.studentId(),
                document.createdAt(),
                document.contentText(),
                Map.copyOf(frequencies),
                length
        );
    }

    private void addTokens(Map<String, Double> frequencies, String text, double weight) {
        for (String token : TextTokenizer.tokenize(text)) {
            frequencies.merge(token, weight, Double::sum);
        }
    }

    private void addLocked(IndexedDocument document) {
        documents.put(document.id(), document);
        totalLength += document.length();
        for (Map.Entry<String, Double> entry : document.termFrequencies().entrySet()) {
            postings.computeIfAbsent(entry.getKey(), key -> new HashMap<>())
                    .put(document.id(), entry.getValue());
        }
    }

    private void removeLocked(long id) {
        IndexedDocument removed = documents.remove(id);
        if (removed == null) {
            return;
        }
        totalLength -= removed.length();
        for (String term : removed.termFrequencies().keySet()) {
            Map<Long, Double> posting = postings.get(term);
            if (posting == null) {
                continue;
            }
            posting.remove(id);
            if (posting.isEmpty()) {
                postings.remove(term);
            }
        }
    }

    /**
     * 单字查询兜底：索引里只有二元词，用户只输入一个汉字时，
     * 把它展开成所有包含该字的词项，避免“搜一个字必然零结果”。
     */
    private List<String> expandTerms(List<String> queryTerms) {
        if (queryTerms == null || queryTerms.isEmpty()) {
            return List.of();
        }
        Set<String> expanded = new LinkedHashSet<>();
        for (String raw : queryTerms) {
            String term = normalize(raw);
            if (term.isEmpty()) {
                continue;
            }
            if (postings.containsKey(term)) {
                expanded.add(term);
                continue;
            }
            if (term.codePointCount(0, term.length()) == 1) {
                postings.keySet().stream()
                        .filter(key -> key.contains(term))
                        .limit(32)
                        .forEach(expanded::add);
            }
        }
        return new ArrayList<>(expanded);
    }

    private boolean matches(IndexedDocument document, QueryFilter filter) {
        if (filter == null) {
            return true;
        }
        if (filter.type() != null && document.type() != filter.type()) {
            return false;
        }
        if (filter.difficulty() != null && !filter.difficulty().isBlank()
                && !filter.difficulty().equalsIgnoreCase(document.difficulty())) {
            return false;
        }
        return filter.studentId() == null
                || document.studentId() == null
                || filter.studentId().equals(document.studentId());
    }

    private double averageLength() {
        if (documents.isEmpty()) {
            return 1.0;
        }
        return Math.max(1e-6, totalLength / documents.size());
    }

    private double inverseDocumentFrequency(int documentFrequency) {
        double total = documents.size();
        return Math.log(1 + (total - documentFrequency + 0.5) / (documentFrequency + 0.5));
    }

    private Comparator<SearchHit> comparator(String mode) {
        if ("latest".equals(mode)) {
            return Comparator.comparing(
                            (SearchHit hit) -> hit.createdAt(),
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(Comparator.comparingLong(SearchHit::id).reversed());
        }
        return Comparator.comparingDouble(SearchHit::score).reversed()
                .thenComparing(Comparator.comparingLong(SearchHit::id).reversed());
    }

    private boolean isAfter(SearchHit hit, Cursor cursor, String mode) {
        if ("latest".equals(mode)) {
            long primary = epochMillis(hit.createdAt());
            long cursorPrimary = (long) cursor.primary();
            return primary < cursorPrimary || (primary == cursorPrimary && hit.id() < cursor.id());
        }
        double score = hit.score();
        return score < cursor.primary() - EPS
                || (Math.abs(score - cursor.primary()) <= EPS && hit.id() < cursor.id());
    }

    private Cursor cursorOf(SearchHit hit, String mode) {
        return new Cursor("latest".equals(mode) ? epochMillis(hit.createdAt()) : hit.score(), hit.id());
    }

    private static long epochMillis(Instant instant) {
        return instant == null ? 0L : instant.toEpochMilli();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static int levenshtein(String left, String right) {
        int[] previous = new int[right.length() + 1];
        int[] current = new int[right.length() + 1];
        for (int j = 0; j <= right.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= left.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= right.length(); j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(
                        Math.min(current[j - 1] + 1, previous[j] + 1),
                        previous[j - 1] + cost
                );
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[right.length()];
    }
}
