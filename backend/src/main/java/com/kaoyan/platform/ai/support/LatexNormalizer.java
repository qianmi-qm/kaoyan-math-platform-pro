package com.kaoyan.platform.ai.support;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模型偶尔会输出裸 LaTeX（没有 $ 定界符）。
 * 前端只渲染 $...$ / $$...$$ / \( \) / \[ \] 包裹的公式，裸命令会以源码形式显示，
 * 用户会以为是乱码。
 *
 * <p>这里做一次**保守**兜底，只在满足全部条件时才包裹：
 * <ol>
 *   <li>整段完全没有 $；</li>
 *   <li>能找到 LaTeX 命令（\lim、\sum 等）；</li>
 *   <li>从第一个命令到结尾不含中文。</li>
 * </ol>
 *
 * <p>为什么第 3 条这么严：题干常见形态是"中文描述 + 尾部公式"，
 * 整段包 $ 会把中文塞进 KaTeX，渲染成红色报错，比直接显示源码更糟。
 * 命令后面还有中文的混排情况不在这里猜，交给提示词约束。
 */
public final class LatexNormalizer {

    private static final Pattern LATEX_COMMAND = Pattern.compile("\\\\[a-zA-Z]+");
    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fa5]");

    private LatexNormalizer() {
    }

    public static String wrapBareTail(String text) {
        if (text == null || text.isEmpty() || text.contains("$")) {
            return text;
        }
        Matcher matcher = LATEX_COMMAND.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        int start = matcher.start();
        String tail = text.substring(start);
        if (CJK.matcher(tail).find()) {
            return text;
        }
        return text.substring(0, start) + "$" + tail + "$";
    }
}
