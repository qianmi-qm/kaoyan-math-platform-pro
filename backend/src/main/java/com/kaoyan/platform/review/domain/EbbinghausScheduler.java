package com.kaoyan.platform.review.domain;

/**
 * 复习进度状态机（纯函数，无 Spring 依赖）。
 *
 * 只负责"这次复习算不算成功、走到第几步"，
 * 下次复习几天后、什么时候算掌握，都由 {@link SpacedRepetitionScheduler} 的 DSR 模型决定。
 *
 * 状态流转：
 * - 记住 → stage + 1
 * - 忘了 → 重置 stage = 0
 * - stage 现在只用于界面上的"第 N 阶段"展示，不再参与毕业判定
 *   （毕业条件是稳定度反推的间隔 ≥ 180 天）
 * - INTERVALS 保留为存量数据迁移时的旧间隔参照
 */
public final class EbbinghausScheduler {

    public static final int[] INTERVALS = {1, 2, 4, 7, 15};

    private EbbinghausScheduler() {
    }

    /**
     * 复习后的新 stage。
     * remembered=true → currentStage + 1（可超过 INTERVALS.length-1，仅用于展示）
     * remembered=false → 0
     * currentStage 为负抛 IllegalArgumentException。
     */
    public static int nextStage(int currentStage, boolean remembered) {
        if (currentStage < 0) {
            throw new IllegalArgumentException("currentStage 不能为负：" + currentStage);
        }
        return remembered ? currentStage + 1 : 0;
    }
}
