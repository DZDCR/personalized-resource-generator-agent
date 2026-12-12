package com.example.learning.logging.core;

/**
 * 把业务内容压成适合放进一行日志的摘要。
 *
 * <p>操作日志和调试日志的要求不同：调试日志只需要知道「发生了什么类型的动作」，
 * 操作日志必须回答「具体做了什么」。所以内容本身要写进日志，而不是只写长度。
 *
 * <p>但原文直接拼进去会破坏两个前提：一条日志必须占一行（否则页面表格错位、
 * grep 也切不准），以及单条记录不能撑爆页面。所以这里做三步：
 * 折叠换行与制表符 → 截断到上限 → 标注原文字数。
 *
 * <p>标注原文字数很重要：读日志的人需要知道「内容被截断了」，而不是以为对方只说了这么几个字。
 */
public final class LogText {

    /** 默认上限：够看清说的是什么，又不会把一行日志拉得过长。 */
    private static final int DEFAULT_MAX_LENGTH = 80;

    private LogText() {
    }

    public static String brief(String text) {
        return brief(text, DEFAULT_MAX_LENGTH);
    }

    public static String brief(String text, int maxLength) {
        if (text == null || text.isEmpty()) {
            return "(空)";
        }
        if (maxLength <= 0) {
            maxLength = DEFAULT_MAX_LENGTH;
        }

        String flat = text
                .replace("\r\n", "\\n")
                .replace("\n", "\\n")
                .replace("\r", "\\n")
                .replace("\t", " ")
                .trim();

        if (flat.isEmpty()) {
            return "(空白)";
        }
        if (flat.length() <= maxLength) {
            return flat;
        }
        return flat.substring(0, maxLength) + "…(共" + text.length() + "字)";
    }
}
