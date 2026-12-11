package com.example.learning.search;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchHighlighterTest {

    @Test
    @DisplayName("命中词包成 em，原文中的 HTML 被转义")
    void highlightEscapesHtml() {
        String html = SearchHighlighter.highlight(
                "<script>递归</script> 与栈", List.of("递归"));

        assertTrue(html.contains("<em>递归</em>"));
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;"));
    }

    @Test
    @DisplayName("片段截取命中词附近内容并加省略号")
    void snippetAroundHit() {
        String content = "前缀".repeat(50) + "递归算法" + "后缀".repeat(50);
        String snippet = SearchHighlighter.snippet(content, "递归", List.of("递归"), 10);

        assertTrue(snippet.contains("<em>递归</em>"));
        assertTrue(snippet.startsWith("…"));
        assertTrue(snippet.endsWith("…"));
        assertTrue(snippet.length() < content.length());
    }

    @Test
    @DisplayName("多关键词按空白拆分，长词优先高亮避免嵌套")
    void multipleNeedles() {
        String html = SearchHighlighter.highlight("递归算法与数据结构", List.of("递归", "算法", "数据结构"));

        assertTrue(html.contains("<em>递归</em>"));
        assertTrue(html.contains("<em>算法</em>"));
        assertTrue(html.contains("<em>数据结构</em>"));
        assertFalse(html.contains("<em><em>"));
    }
}
