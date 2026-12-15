package com.kaoyan.platform.ai.embedding;

import java.util.regex.Pattern;

/**
 * 构造用于 embedding 的文本。
 *
 * <p>数学题直接拿原始题干去 embed 效果差：LaTeX 定界符（$、\( \)）是噪声，
 * 全角括号/逗号会让同义表述在向量空间里被拉开，大量连续空格也会稀释语义。
 * 这里只做确定性清洗，不改变题意。
 *
 * <p>不拼参考解析：解析可能为空，且解析文本长、会把题干语义稀释掉。
 *
 * <p>不拼知识点名称：在线查询（拍照识别出的题干）拿不到可靠知识点，
 * 重建侧一旦拼了知识点，两侧文本构造就不对称，相似度不可比。
 * 知识点改用打分时的 overlap 项体现。
 */
final class EmbeddingTextBuilder {

    /** 行内/块级 LaTeX 定界符，只剥壳保留内部公式 */
    private static final Pattern LATEX_DELIMITER = Pattern.compile("\\$\\$?|\\\\\\(|\\\\\\)|\\\\\\[|\\\\\\]");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00A0]+");
    private static final int MAX_CHARS = 2000;

    private EmbeddingTextBuilder() {
    }

    static String build(String content, String options) {
        StringBuilder text = new StringBuilder(normalize(content));
        if (options != null && !options.isBlank()) {
            text.append('\n').append(normalize(options));
        }
        String built = text.toString().trim();
        return built.length() <= MAX_CHARS ? built : built.substring(0, MAX_CHARS);
    }

    static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String value = LATEX_DELIMITER.matcher(raw).replaceAll("");
        value = toHalfWidth(value);
        return WHITESPACE.matcher(value).replaceAll(" ").trim();
    }

    /** 全角 ASCII（！到 ～）转半角，中文标点不动，避免把句号也改了 */
    private static String toHalfWidth(String value) {
        char[] chars = value.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            if (chars[i] >= '\uFF01' && chars[i] <= '\uFF5E') {
                chars[i] = (char) (chars[i] - 0xFEE0);
            } else if (chars[i] == '\u3000') {
                chars[i] = ' ';
            }
        }
        return new String(chars);
    }
}
