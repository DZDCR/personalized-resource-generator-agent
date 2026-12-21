package com.example.learning.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 高亮片段生成：先把原文做 HTML 转义，再把命中词包成 {@code <em>}。
 * 前端把 {@code em} 渲染成红色 span，不在客户端二次拼 HTML。
 */
public final class SearchHighlighter {

    private static final int MAX_NEEDLES = 16;

    private SearchHighlighter() {
    }

    public static String highlight(String text, List<String> needles) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        List<String> effective = normalizeNeedles(needles);
        if (effective.isEmpty()) {
            return escape(text);
        }
        String lower = text.toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(text.length() + 32);
        int cursor = 0;
        while (cursor < text.length()) {
            Match match = firstMatch(lower, effective, cursor);
            if (match == null) {
                out.append(escape(text.substring(cursor)));
                break;
            }
            out.append(escape(text.substring(cursor, match.position())));
            out.append("<em>")
                    .append(escape(text.substring(match.position(), match.position() + match.needle().length())))
                    .append("</em>");
            cursor = match.position() + match.needle().length();
        }
        return out.toString();
    }

    /**
     * 截取命中词附近的一段正文并高亮。
     *
     * @param content     正文（JSON 抽取后的纯文本）
     * @param query       用户原始查询
     * @param matchedTerms 倒排索引实际命中的词项
     * @param radius      命中词前后保留的字符数
     */
    public static String snippet(String content, String query, List<String> matchedTerms, int radius) {
        if (content == null || content.isBlank()) {
            return "";
        }
        List<String> needles = normalizeNeedles(mergeNeedles(query, matchedTerms));
        int position = 0;
        int hitLength = 0;
        if (!needles.isEmpty()) {
            Match match = firstMatch(content.toLowerCase(Locale.ROOT), needles, 0);
            if (match != null) {
                position = match.position();
                hitLength = match.needle().length();
            }
        }
        int start = Math.max(0, position - radius);
        int end = Math.min(content.length(), position + hitLength + radius);
        String window = content.substring(start, end);
        StringBuilder snippet = new StringBuilder();
        if (start > 0) {
            snippet.append('…');
        }
        snippet.append(window);
        if (end < content.length()) {
            snippet.append('…');
        }
        return highlight(snippet.toString(), needles);
    }

    public static List<String> mergeNeedles(String query, List<String> matchedTerms) {
        Set<String> merged = new LinkedHashSet<>();
        if (query != null) {
            for (String part : query.trim().split("\\s+")) {
                if (!part.isBlank()) {
                    merged.add(part.trim());
                }
            }
            merged.addAll(TextTokenizer.tokenize(query));
        }
        if (matchedTerms != null) {
            merged.addAll(matchedTerms);
        }
        return new ArrayList<>(merged);
    }

    private static List<String> normalizeNeedles(List<String> needles) {
        if (needles == null || needles.isEmpty()) {
            return List.of();
        }
        Set<String> distinct = new LinkedHashSet<>();
        for (String needle : needles) {
            if (needle != null && !needle.isBlank()) {
                distinct.add(needle.trim());
            }
        }
        return distinct.stream()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .limit(MAX_NEEDLES)
                .toList();
    }

    private static Match firstMatch(String lowerText, List<String> needles, int from) {
        int bestPosition = -1;
        String bestNeedle = null;
        for (String needle : needles) {
            int position = lowerText.indexOf(needle.toLowerCase(Locale.ROOT), from);
            if (position < 0) {
                continue;
            }
            if (bestPosition < 0 || position < bestPosition
                    || (position == bestPosition && needle.length() > bestNeedle.length())) {
                bestPosition = position;
                bestNeedle = needle;
            }
        }
        return bestPosition < 0 ? null : new Match(bestPosition, bestNeedle);
    }

    private static String escape(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                default -> escaped.append(ch);
            }
        }
        return escaped.toString();
    }

    private record Match(int position, String needle) {
    }
}
