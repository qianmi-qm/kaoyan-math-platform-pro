package com.kaoyan.platform.ai.support;

import com.kaoyan.platform.common.support.Hashing;
import java.util.Locale;

/** 用户答案指纹：同一题不同错答必须得到不同 hash，空格/大小写做归一化。 */
public final class AnswerFingerprint {

    private AnswerFingerprint() {
    }

    public static String hash(String answer) {
        String normalized = answer == null ? "" : answer.trim().toLowerCase(Locale.ROOT);
        return Hashing.sha256Hex(normalized);
    }
}
