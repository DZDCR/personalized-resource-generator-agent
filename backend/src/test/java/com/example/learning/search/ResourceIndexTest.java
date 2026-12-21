package com.example.learning.search;

import com.example.learning.resource.entity.ResourceEntity.ResourceType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceIndexTest {

    private static final ResourceIndex.QueryFilter NO_FILTER =
            new ResourceIndex.QueryFilter(null, null, null);

    @Test
    @DisplayName("中文短语通过二元词命中倒排表")
    void chinesePhraseSearch() {
        ResourceIndex index = new ResourceIndex();
        index.index(document(1L, ResourceType.DOC, "红色手机壳",
                "这是一款红色手机壳，适配主流机型。", Instant.now()));

        ResourceIndex.Page page = index.search(
                TextTokenizer.distinctTokens("手机"), NO_FILTER, "relevance", null, 10);

        assertEquals(1, page.total());
        assertEquals(1, page.hits().size());
        assertEquals(1L, page.hits().get(0).id());
        assertTrue(page.hits().get(0).score() > 0);
        assertTrue(page.hits().get(0).matchedTerms().contains("手机"));
    }

    @Test
    @DisplayName("主题字段权重高于正文（fields boost=2）")
    void titleBoost() {
        ResourceIndex index = new ResourceIndex();
        index.index(document(1L, ResourceType.DOC, "递归算法入门",
                "本文介绍算法的基本概念。", Instant.now()));
        index.index(document(2L, ResourceType.DOC, "算法入门",
                "递归是一种函数调用自身的技巧。", Instant.now()));

        ResourceIndex.Page page = index.search(
                TextTokenizer.distinctTokens("递归"), NO_FILTER, "relevance", null, 10);

        assertEquals(2, page.total());
        assertEquals(1L, page.hits().get(0).id(), "主题命中应排在正文命中之前");
        assertTrue(page.hits().get(0).score() > page.hits().get(1).score());
    }

    @Test
    @DisplayName("search_after 游标翻页不重不漏，最后一页 nextCursor 为空")
    void searchAfterPagination() {
        ResourceIndex index = new ResourceIndex();
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        for (int i = 1; i <= 25; i++) {
            index.index(document(i, ResourceType.DOC, "算法专题 " + i,
                    "第 " + i + " 篇算法练习。", base.plusSeconds(i)));
        }

        List<Long> ids = new ArrayList<>();
        ResourceIndex.Cursor cursor = null;
        int pages = 0;
        do {
            ResourceIndex.Page page = index.search(
                    TextTokenizer.distinctTokens("算法"), NO_FILTER, "relevance", cursor, 10);
            assertEquals(25, page.total());
            page.hits().forEach(hit -> ids.add(hit.id()));
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null && pages < 10);

        assertEquals(3, pages);
        assertEquals(25, ids.size());
        assertEquals(25, new HashSet<>(ids).size(), "游标翻页不应重复或遗漏");
    }

    @Test
    @DisplayName("latest 排序按创建时间倒序，游标同样连续")
    void latestSort() {
        ResourceIndex index = new ResourceIndex();
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        index.index(document(1L, ResourceType.DOC, "递归", "内容一", base));
        index.index(document(2L, ResourceType.DOC, "递归", "内容二", base.plusSeconds(60)));
        index.index(document(3L, ResourceType.DOC, "递归", "内容三", base.plusSeconds(120)));

        ResourceIndex.Page first = index.search(List.of("递归"), NO_FILTER, "latest", null, 2);
        assertEquals(3L, first.hits().get(0).id());
        assertEquals(2L, first.hits().get(1).id());
        assertNotNull(first.nextCursor());

        ResourceIndex.Page second = index.search(List.of("递归"), NO_FILTER, "latest", first.nextCursor(), 2);
        assertEquals(1, second.hits().size());
        assertEquals(1L, second.hits().get(0).id());
        assertNull(second.nextCursor());
    }

    @Test
    @DisplayName("类型与难度筛选在索引侧完成")
    void filters() {
        ResourceIndex index = new ResourceIndex();
        index.index(document(1L, ResourceType.DOC, "递归", "内容", Instant.now()));
        index.index(document(2L, ResourceType.QUIZ, "递归题库", "内容", Instant.now()));
        index.index(new SearchDocument(3L, ResourceType.QUIZ, "递归进阶", "hard", 1L,
                Instant.now(), "内容"));

        ResourceIndex.Page quiz = index.search(List.of("递归"),
                new ResourceIndex.QueryFilter(ResourceType.QUIZ, null, null), "relevance", null, 10);
        assertEquals(2, quiz.total());

        ResourceIndex.Page hard = index.search(List.of("递归"),
                new ResourceIndex.QueryFilter(null, "hard", null), "relevance", null, 10);
        assertEquals(1, hard.total());
        assertEquals(3L, hard.hits().get(0).id());
    }

    @Test
    @DisplayName("空关键词等价于 match_all，并遵守筛选条件")
    void matchAll() {
        ResourceIndex index = new ResourceIndex();
        index.index(document(1L, ResourceType.DOC, "递归", "内容", Instant.now()));
        index.index(document(2L, ResourceType.READING, "栈", "内容", Instant.now()));

        ResourceIndex.Page page = index.search(List.of(), NO_FILTER, "latest", null, 10);
        assertEquals(2, page.total());
        assertEquals(2, page.hits().size());
    }

    @Test
    @DisplayName("下拉联想优先给出主题，再给词项")
    void suggestions() {
        ResourceIndex index = new ResourceIndex();
        index.index(document(1L, ResourceType.DOC, "递归算法入门", "递归与栈", Instant.now()));
        index.index(document(2L, ResourceType.DOC, "递归练习题", "递归练习", Instant.now()));

        List<ResourceIndex.Suggestion> suggestions = index.suggest("递归", 8);
        assertFalse(suggestions.isEmpty());
        assertTrue(suggestions.stream().anyMatch(item -> item.text().equals("递归算法入门")));
        assertTrue(suggestions.stream().anyMatch(item -> item.text().equals("递归练习题")));
    }

    @Test
    @DisplayName("零结果时给出最接近的词项（拼写纠错）")
    void closestTerm() {
        ResourceIndex index = new ResourceIndex();
        index.index(document(1L, ResourceType.DOC, "recursion", "recursion basics", Instant.now()));
        index.index(document(2L, ResourceType.DOC, "栈与调用", "函数调用栈", Instant.now()));

        assertEquals("recursion", index.closestTerm("recurson"));
        assertNull(index.closestTerm("完全无关的查询"));
    }

    @Test
    @DisplayName("覆盖写入同一 id 不会留下旧词项")
    void reindexReplacesOldTerms() {
        ResourceIndex index = new ResourceIndex();
        index.index(document(1L, ResourceType.DOC, "递归", "内容", Instant.now()));
        index.index(document(1L, ResourceType.DOC, "栈", "内容", Instant.now()));

        assertEquals(0, index.search(List.of("递归"), NO_FILTER, "relevance", null, 10).total());
        assertEquals(1, index.search(List.of("栈"), NO_FILTER, "relevance", null, 10).total());
        assertEquals(1, index.size());
    }

    @Test
    @DisplayName("业务加权：开启后本人资源排到前面，默认不加权时排序不变")
    void studentBoostPrefersOwnResource() {
        ResourceIndex.QueryFilter filter = new ResourceIndex.QueryFilter(null, null, 1L);

        ResourceIndex plain = new ResourceIndex();
        plain.index(document(1L, ResourceType.DOC, "递归算法", "递归与终止条件", 1L, Instant.now()));
        plain.index(document(2L, ResourceType.DOC, "递归算法", "递归与终止条件", null, Instant.now()));
        ResourceIndex.Page plainPage = plain.search(TextTokenizer.distinctTokens("递归"),
                filter, "relevance", null, 10);
        assertEquals(2L, plainPage.hits().get(0).id(), "默认配置下同分按 id 倒序，行为保持不变");

        ResourceIndex boosted = new ResourceIndex();
        boosted.configureBusinessBoost(1.5, 0.0, 30.0);
        boosted.index(document(1L, ResourceType.DOC, "递归算法", "递归与终止条件", 1L, Instant.now()));
        boosted.index(document(2L, ResourceType.DOC, "递归算法", "递归与终止条件", null, Instant.now()));
        ResourceIndex.Page boostedPage = boosted.search(TextTokenizer.distinctTokens("递归"),
                filter, "relevance", null, 10);
        assertEquals(1L, boostedPage.hits().get(0).id(), "本人资源加权后应排第一");
        assertTrue(boostedPage.hits().get(0).score() > plainPage.hits().get(1).score());
    }

    @Test
    @DisplayName("业务加权：新近度衰减让新资源占优，默认不加权时排序不变")
    void recencyBoostPrefersNewResource() {
        Instant now = Instant.now();
        Instant old = now.minusSeconds(60L * 24 * 3600);

        ResourceIndex plain = new ResourceIndex();
        plain.index(document(1L, ResourceType.DOC, "数据库索引", "B+ 树与倒排索引", 1L, now));
        plain.index(document(2L, ResourceType.DOC, "数据库索引", "B+ 树与倒排索引", 1L, old));
        ResourceIndex.Page plainPage = plain.search(TextTokenizer.distinctTokens("索引"),
                NO_FILTER, "relevance", null, 10);
        assertEquals(2L, plainPage.hits().get(0).id(), "默认关闭新近度加权，同分按 id 倒序");

        ResourceIndex boosted = new ResourceIndex();
        boosted.configureBusinessBoost(1.0, 1.0, 30.0);
        boosted.index(document(1L, ResourceType.DOC, "数据库索引", "B+ 树与倒排索引", 1L, now));
        boosted.index(document(2L, ResourceType.DOC, "数据库索引", "B+ 树与倒排索引", 1L, old));
        ResourceIndex.Page boostedPage = boosted.search(TextTokenizer.distinctTokens("索引"),
                NO_FILTER, "relevance", null, 10);
        assertEquals(1L, boostedPage.hits().get(0).id(), "新资源应因衰减因子占优");
        assertTrue(boostedPage.hits().get(0).score() > plainPage.hits().get(1).score());
    }

    private static SearchDocument document(long id, ResourceType type, String topic,
                                           String content, Instant createdAt) {
        return document(id, type, topic, content, 1L, createdAt);
    }

    private static SearchDocument document(long id, ResourceType type, String topic,
                                           String content, Long studentId, Instant createdAt) {
        return new SearchDocument(id, type, topic, "medium", studentId, createdAt, content);
    }
}
