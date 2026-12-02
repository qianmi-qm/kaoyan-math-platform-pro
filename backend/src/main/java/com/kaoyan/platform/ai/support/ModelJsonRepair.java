package com.kaoyan.platform.ai.support;

/**
 * 修复大模型返回的"几乎合法"的 JSON。
 *
 * <p>为什么需要：数学题必然带 LaTeX（{@code $\lim_{x\to0}\frac{\sin x}{x}$}），
 * 模型按自然语言习惯输出单反斜杠，而 JSON 里 {@code \l}、{@code \s} 不是合法转义，
 * {@code readTree} 会直接抛异常，导致整段识别结果被当成纯文本兜底。
 *
 * <p>为什么不能用一条正则搞定：{@code \t}、{@code \f}、{@code \n} 既是 JSON 合法转义，
 * 也是 LaTeX 命令前缀（{@code \to}、{@code \frac}、{@code \neq}）。只看一个字符必然误判，
 * 必须往后多看一位：转义字母后面还跟着字母，就是 LaTeX 命令，不是控制字符。
 *
 * <p>只做两件确定性修复，不改语义：补反斜杠、去尾部逗号。
 * 注释、单引号、缺引号等更复杂的破损不在这里猜，交给上层兜底。
 */
public final class ModelJsonRepair {

    private static final String TRAILING_COMMA = ",\\s*([}\\]])";

    private ModelJsonRepair() {
    }

    public static String repair(String json) {
        if (json == null || json.isEmpty()) {
            return "";
        }
        return fixBackslashes(json).replaceAll(TRAILING_COMMA, "$1");
    }

    private static String fixBackslashes(String json) {
        StringBuilder out = new StringBuilder(json.length() + 16);
        int i = 0;
        while (i < json.length()) {
            char c = json.charAt(i);
            if (c != '\\' || i + 1 >= json.length()) {
                out.append(c);
                i++;
                continue;
            }
            char next = json.charAt(i + 1);
            if (isLegalEscape(json, i, next)) {
                out.append(c).append(next);
            } else {
                // LaTeX 命令：补一个反斜杠，JSON 解析后就能还原成单个 \
                out.append("\\\\").append(next);
            }
            i += 2;
        }
        return out.toString();
    }

    private static boolean isLegalEscape(String json, int index, char next) {
        if (next == '"' || next == '\\' || next == '/') {
            return true;
        }
        if (next == 'n') {
            // \n 的歧义无法消除：换行比 \neq / \nabla 更常见，一律按换行处理；
            // 代价是少数 LaTeX 命令会退化成换行+文本，但不会导致解析失败
            return true;
        }
        if (next == 'b' || next == 'f' || next == 'r' || next == 't') {
            // \to / \frac / \rho / \beta：转义字母后面还有字母，说明是 LaTeX 命令
            boolean followedByLetter = index + 2 < json.length()
                    && Character.isLetter(json.charAt(index + 2));
            return !followedByLetter;
        }
        if (next == 'u') {
            return index + 5 < json.length() && isHex4(json, index + 2);
        }
        return false;
    }

    private static boolean isHex4(String json, int start) {
        for (int i = start; i < start + 4; i++) {
            if (Character.digit(json.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }
}
