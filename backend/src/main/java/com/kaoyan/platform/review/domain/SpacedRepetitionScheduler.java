package com.kaoyan.platform.review.domain;

import java.time.LocalDate;

/**
 * 间隔重复调度：DSR（Difficulty / Stability / Retrievability）模型。
 *
 * 与艾宾浩斯固定间隔的区别：每道题独立维护"难度"和"记忆稳定度"，
 * 复习间隔由稳定度和目标保留率反推，而不是所有题共用 1/2/4/7/15 天。
 * 同样复习成功一次，简单题的间隔会比难题拉得更长；临期才想起来
 * 说明这次回忆价值高，间隔涨幅也更大。
 *
 * 模型思想参考 Free Spaced Repetition Scheduler（FSRS）公开的论文与算法描述，
 * 公式系数按本项目场景自行拟定并独立实现，未复制任何开源项目的源代码。
 *
 * 纯函数、无 Spring 依赖，便于单测。
 */
public final class SpacedRepetitionScheduler {

    /** 难度取值区间：1 最容易，10 最难 */
    public static final double MIN_DIFFICULTY = 1.0;
    public static final double MAX_DIFFICULTY = 10.0;

    /** 新入队的初始状态 */
    public static final double INITIAL_DIFFICULTY = 5.0;
    public static final double INITIAL_STABILITY = 1.0;

    /** 目标保留率：排期时让记忆保留率降到该值时到期 */
    public static final double TARGET_RETENTION = 0.9;

    /** 单次间隔上限（天），防止稳定度累积导致异常大的日期 */
    public static final int MAX_INTERVAL_DAYS = 365;

    // 遗忘曲线常量：保证 elapsed == stability 时保留率恰为 0.9
    private static final double DECAY = -0.5;
    private static final double FACTOR = 19.0 / 81.0;

    private SpacedRepetitionScheduler() {
    }

    /**
     * 记忆保留率 R = (1 + FACTOR * t / S) ^ DECAY。
     * t=0 视为刚复习完，保留率 1.0；t=S 时恰好 0.9。
     *
     * @param stability   记忆稳定度（天），必须 > 0
     * @param elapsedDays 距上次复习的天数，负数按 0 处理
     */
    public static double retrievability(double stability, long elapsedDays) {
        if (stability <= 0) {
            throw new IllegalArgumentException("stability 必须为正：" + stability);
        }
        long elapsed = Math.max(0, elapsedDays);
        return Math.pow(1 + FACTOR * elapsed / stability, DECAY);
    }

    /**
     * 由稳定度反推间隔天数：让保留率降到 targetRetention 那天到期。
     * 目标保留率 0.9 时间隔约等于稳定度本身。
     *
     * @param targetRetention 取值 (0, 1)
     */
    public static int intervalDays(double stability, double targetRetention) {
        requireStability(stability);
        if (targetRetention <= 0 || targetRetention > 1) {
            throw new IllegalArgumentException("targetRetention 必须在 (0,1]：" + targetRetention);
        }
        double days = stability * (Math.pow(targetRetention, 1 / DECAY) - 1) / FACTOR;
        return clampInterval((int) Math.round(days));
    }

    /** 默认目标保留率 0.9 下的间隔天数 */
    public static int intervalDays(double stability) {
        return intervalDays(stability, TARGET_RETENTION);
    }

    /**
     * 难度更新。
     * - 忘了：难度上调 1.2（封顶 10）
     * - 记住：按当时的保留率下调，回忆得越轻松（R 越接近 1）降得越多
     */
    public static double nextDifficulty(double difficulty, double retention, boolean remembered) {
        requireDifficulty(difficulty);
        requireRetention(retention);
        if (remembered) {
            return clampDifficulty(difficulty - 0.4 * retention);
        }
        return clampDifficulty(difficulty + 1.2);
    }

    /**
     * 稳定度更新。
     * - 忘了：回退到 0.3S 左右，题目越难回退越狠（下限 1 天）
     * - 记住：按 (1-R) 与难度共同放大涨幅；R 越低说明这次回忆越吃力，
     *   间隔涨得越多，但难度高的题涨幅会被压低。
     *   稳定度较小时额外给一个线性起步（+1.5 天），避免早期每次都只涨 1 天。
     */
    public static double nextStability(double stability, double difficulty,
                                       double retention, boolean remembered) {
        requireStability(stability);
        requireDifficulty(difficulty);
        requireRetention(retention);
        if (remembered) {
            double gain = 1 + 6.0 * (1 - retention) * (11 - difficulty) / 10;
            double grown = stability * gain;
            if (stability < 4) {
                grown = Math.max(grown, stability + 1.5);
            }
            return Math.max(INITIAL_STABILITY, grown);
        }
        double keepRatio = 0.3 * (2 - (difficulty - MIN_DIFFICULTY) / (MAX_DIFFICULTY - MIN_DIFFICULTY));
        return Math.max(INITIAL_STABILITY, stability * keepRatio);
    }

    /** 下次复习日：从"实际复习日"起算，与艾宾浩斯实现保持一致的顺延语义 */
    public static LocalDate nextReviewDate(double stability, LocalDate reviewedOn) {
        return reviewedOn.plusDays(intervalDays(stability));
    }

    /** 首次入队（答错）：稳定度取初始值，次日复习 */
    public static LocalDate firstReviewDate(LocalDate answeredOn) {
        return answeredOn.plusDays(intervalDays(INITIAL_STABILITY));
    }

    /**
     * 老数据迁移：把艾宾浩斯当前 stage 对应的固定间隔当作初始稳定度。
     * 这样存量题目第一次走 DSR 时不会因为稳定度缺失而被拉成超长间隔。
     */
    public static double stabilityFromLegacyStage(int stage) {
        int[] legacy = EbbinghausScheduler.INTERVALS;
        if (stage < 0) {
            return INITIAL_STABILITY;
        }
        return legacy[Math.min(stage, legacy.length - 1)];
    }

    private static void requireStability(double stability) {
        if (stability <= 0) {
            throw new IllegalArgumentException("stability 必须为正：" + stability);
        }
    }

    private static void requireDifficulty(double difficulty) {
        if (difficulty < MIN_DIFFICULTY || difficulty > MAX_DIFFICULTY) {
            throw new IllegalArgumentException("difficulty 越界：" + difficulty);
        }
    }

    private static void requireRetention(double retention) {
        if (retention <= 0 || retention > 1) {
            throw new IllegalArgumentException("retention 必须在 (0,1]：" + retention);
        }
    }

    private static double clampDifficulty(double difficulty) {
        return Math.max(MIN_DIFFICULTY, Math.min(MAX_DIFFICULTY, difficulty));
    }

    private static int clampInterval(int days) {
        return Math.max(1, Math.min(MAX_INTERVAL_DAYS, days));
    }
}
