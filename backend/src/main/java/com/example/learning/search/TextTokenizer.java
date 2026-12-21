package com.example.learning.search;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 轻量分词器：中文按二元切分（bigram），英文 / 数字按连续字符切分。
 *
 * <p>生产环境的 Elasticsearch 通常安装 analysis-ik 做中文分词。本项目不引入外部检索集群，
 * 用 bigram 近似 IK 的切词效果：查询“手机”能命中“红色手机壳”，查询整句也不会退化成
 * 一个词而导致搜不到。索引与查询必须使用同一个分词器，否则词项对不上。
 */
public final class TextTokenizer {

    private TextTokenizer() {
    }

    /** 分词并去重，保持首次出现的顺序。 */
    public static List<String> distinctTokens(String text) {
        Set<String> distinct = new LinkedHashSet<>(tokenize(text));
        return new ArrayList<>(distinct);
    }

    /**
     * 切词规则：
     * <ul>
     *   <li>汉字连续段：长度 1 时保留单字，否则输出相邻二元组（“红色手机壳”→红色/色手/手机/机壳）</li>
     *   <li>字母数字连续段：整体作为一个词（“recursion” / “doc1”）</li>
     *   <li>标点、空白、符号只作为分隔符</li>
     * </ul>
     */
    public static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return tokens;
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder run = new StringBuilder();
        boolean cjkRun = false;
        int index = 0;
        while (index < normalized.length()) {
            int codePoint = normalized.codePointAt(index);
            boolean cjk = isCjk(codePoint);
            boolean word = Character.isLetterOrDigit(codePoint);
            if (cjk || word) {
                if (run.length() > 0 && cjk != cjkRun) {
                    flush(run, cjkRun, tokens);
                    run.setLength(0);
                }
                cjkRun = cjk;
                run.appendCodePoint(codePoint);
            } else if (run.length() > 0) {
                flush(run, cjkRun, tokens);
                run.setLength(0);
                cjkRun = false;
            }
            index += Character.charCount(codePoint);
        }
        if (run.length() > 0) {
            flush(run, cjkRun, tokens);
        }
        return tokens;
    }

    private static void flush(StringBuilder run, boolean cjkRun, List<String> tokens) {
        if (cjkRun) {
            int[] codePoints = run.toString().codePoints().toArray();
            if (codePoints.length == 1) {
                tokens.add(new String(codePoints, 0, 1));
                return;
            }
            for (int i = 0; i < codePoints.length - 1; i++) {
                tokens.add(new String(codePoints, i, 2));
            }
        } else {
            tokens.add(run.toString());
        }
    }

    private static boolean isCjk(int codePoint) {
        return Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN;
    }
}
