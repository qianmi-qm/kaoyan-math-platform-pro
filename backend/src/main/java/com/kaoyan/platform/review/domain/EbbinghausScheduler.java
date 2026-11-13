package com.kaoyan.platform.review.domain;

/**
 * 复习进度状态机（纯函数，无 Spring 依赖）。
 *
 * 只负责"这次复习算不算成功、走到第几步、什么时候算掌握"，
 * 具体下次复习几天后由 {@link SpacedRepetitionScheduler} 的 DSR 模型决定。
 *
 * 状态流转：
 * - 记住 → stage + 1
 * - 忘了 → 重置 stage = 0
 * - stage 越过 INTERVALS 末尾 → 队列完成（isFinished）
 * - INTERVALS 保留为存量数据迁移时的旧间隔参照
 */
public final class EbbinghausScheduler {

    public static final int[] INTERVALS = {1, 2, 4, 7, 15};

    private EbbinghausScheduler() {
    }

    /**
     * 复习后的新 stage。
     * remembered=true → currentStage + 1（可超过 INTERVALS.length-1，配合 isFinished 使用）
     * remembered=false → 0
     * currentStage 为负抛 IllegalArgumentException。
     */
    public static int nextStage(int currentStage, boolean remembered) {
        if (currentStage < 0) {
            throw new IllegalArgumentException("currentStage 不能为负：" + currentStage);
        }
        return remembered ? currentStage + 1 : 0;
    }

    /** stage 已越过最后一个周期下标 → 该题复习完成 */
    public static boolean isFinished(int stage) {
        return stage >= INTERVALS.length;
    }
}
