package com.example.learning.search;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextTokenizerTest {

    @Test
    @DisplayName("中文按二元切分，整句不会被当成一个词")
    void chineseBigram() {
        List<String> tokens = TextTokenizer.tokenize("红色手机壳");
        assertTrue(tokens.contains("红色"));
        assertTrue(tokens.contains("色手"));
        assertTrue(tokens.contains("手机"));
        assertTrue(tokens.contains("机壳"));
        assertFalse(tokens.contains("红色手机壳"));
    }

    @Test
    @DisplayName("英文按连续字母数字切分并统一小写")
    void englishWords() {
        assertEquals(List.of("red", "phone", "case", "123"),
                TextTokenizer.tokenize("Red Phone case 123"));
    }

    @Test
    @DisplayName("中英文混排各自切分，全角字符先做 NFKC 归一化")
    void mixedText() {
        List<String> tokens = TextTokenizer.tokenize("用Ｊａｖａ写递归");
        assertTrue(tokens.contains("java"));
        assertTrue(tokens.contains("递归"));
        assertTrue(tokens.contains("写递"));
    }

    @Test
    @DisplayName("distinctTokens 去重且保持首次出现顺序")
    void distinctTokens() {
        assertEquals(List.of("递归", "归算"), TextTokenizer.distinctTokens("递归 递归 归算"));
    }
}
