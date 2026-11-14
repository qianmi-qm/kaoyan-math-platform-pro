package com.kaoyan.platform.review.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 复习进度状态机测试：不连库、不改系统时间。
 * 具体间隔由 SpacedRepetitionSchedulerTest 覆盖。
 */
@DisplayName("复习进度状态机")
class EbbinghausSchedulerTest {

    @Test
    @DisplayName("记住 → 周期推进：stage 0→1，stage 3→4")
    void nextStage_remembered() {
        assertEquals(1, EbbinghausScheduler.nextStage(0, true));
        assertEquals(4, EbbinghausScheduler.nextStage(3, true));
    }

    @Test
    @DisplayName("忘了 → 重置回 stage 0")
    void nextStage_forgotten() {
        assertEquals(0, EbbinghausScheduler.nextStage(3, false));
    }

    @Test
    @DisplayName("非法 stage 抛异常")
    void nextStage_negativeThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> EbbinghausScheduler.nextStage(-1, true));
    }
}
