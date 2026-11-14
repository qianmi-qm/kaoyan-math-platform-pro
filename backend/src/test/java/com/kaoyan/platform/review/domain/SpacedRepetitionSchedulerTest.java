package com.kaoyan.platform.review.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * DSR 调度纯函数测试：不连库、不改系统时间。
 * 只断言数学关系与边界，不锁死具体系数，便于后续调参。
 */
@DisplayName("DSR 间隔重复调度")
class SpacedRepetitionSchedulerTest {

    private static final double DELTA = 1e-6;
    private static final LocalDate AUG_10 = LocalDate.of(2026, 8, 10);

    @Test
    @DisplayName("保留率：刚复习完为 1，经过一个稳定度周期降到 0.9")
    void retrievability_curve() {
        assertEquals(1.0, SpacedRepetitionScheduler.retrievability(10, 0), DELTA);
        assertEquals(0.9, SpacedRepetitionScheduler.retrievability(10, 10), DELTA);
        // 超过稳定度后继续下降，但仍为正
        double later = SpacedRepetitionScheduler.retrievability(10, 30);
        assertTrue(later < 0.9 && later > 0, "逾期越久保留率越低：" + later);
    }

    @Test
    @DisplayName("保留率：非法稳定度抛异常，负数天数按 0 处理")
    void retrievability_invalid() {
        assertThrows(IllegalArgumentException.class, () -> SpacedRepetitionScheduler.retrievability(0, 1));
        assertEquals(1.0, SpacedRepetitionScheduler.retrievability(10, -5), DELTA);
    }

    @Test
    @DisplayName("间隔换算：目标保留率 0.9 时间隔约等于稳定度")
    void intervalDays_matchesStability() {
        assertEquals(10, SpacedRepetitionScheduler.intervalDays(10));
        assertEquals(1, SpacedRepetitionScheduler.intervalDays(1));
    }

    @Test
    @DisplayName("间隔换算：目标保留率越低，间隔越长；超长有上限")
    void intervalDays_bounds() {
        assertTrue(SpacedRepetitionScheduler.intervalDays(10, 0.8)
                > SpacedRepetitionScheduler.intervalDays(10, 0.9));
        assertEquals(SpacedRepetitionScheduler.MAX_INTERVAL_DAYS,
                SpacedRepetitionScheduler.intervalDays(100_000));
        assertEquals(1, SpacedRepetitionScheduler.intervalDays(0.01));
        assertThrows(IllegalArgumentException.class,
                () -> SpacedRepetitionScheduler.intervalDays(10, 0));
    }

    @Test
    @DisplayName("记住 → 稳定度增长，间隔变长")
    void stability_rememberedGrows() {
        double retention = SpacedRepetitionScheduler.retrievability(10, 10);
        double next = SpacedRepetitionScheduler.nextStability(10, 5, retention, true);
        assertTrue(next > 10, "记住后稳定度应增长：" + next);
        assertTrue(SpacedRepetitionScheduler.intervalDays(next)
                > SpacedRepetitionScheduler.intervalDays(10));
    }

    @Test
    @DisplayName("忘了 → 稳定度回退，间隔变短")
    void stability_forgottenDrops() {
        double retention = SpacedRepetitionScheduler.retrievability(10, 10);
        double next = SpacedRepetitionScheduler.nextStability(10, 5, retention, false);
        assertTrue(next < 10, "忘记后稳定度应回退：" + next);
        assertTrue(next >= SpacedRepetitionScheduler.INITIAL_STABILITY);
    }

    @Test
    @DisplayName("同类条件下简单题的稳定度涨幅高于难题")
    void stability_easierGrowsFaster() {
        double retention = SpacedRepetitionScheduler.retrievability(10, 10);
        double easy = SpacedRepetitionScheduler.nextStability(10, 1, retention, true);
        double hard = SpacedRepetitionScheduler.nextStability(10, 10, retention, true);
        assertTrue(easy > hard, "easy=" + easy + ", hard=" + hard);
    }

    @Test
    @DisplayName("难度：忘了上调、记住下调，且始终落在 1~10")
    void difficulty_updates() {
        assertTrue(SpacedRepetitionScheduler.nextDifficulty(5, 0.9, false) > 5);
        assertTrue(SpacedRepetitionScheduler.nextDifficulty(5, 0.9, true) < 5);
        assertEquals(SpacedRepetitionScheduler.MAX_DIFFICULTY,
                SpacedRepetitionScheduler.nextDifficulty(9.9, 0.9, false), DELTA);
        assertEquals(SpacedRepetitionScheduler.MIN_DIFFICULTY,
                SpacedRepetitionScheduler.nextDifficulty(1.1, 1.0, true), DELTA);
    }

    @Test
    @DisplayName("难度入参越界抛异常")
    void difficulty_invalid() {
        assertThrows(IllegalArgumentException.class,
                () -> SpacedRepetitionScheduler.nextDifficulty(0.5, 0.9, true));
        assertThrows(IllegalArgumentException.class,
                () -> SpacedRepetitionScheduler.nextDifficulty(11, 0.9, true));
    }

    @Test
    @DisplayName("下次复习日从实际复习日起算：8-10 复习、稳定度 10 天 → 8-20")
    void nextReviewDate_fromActualDate() {
        assertEquals(LocalDate.of(2026, 8, 20),
                SpacedRepetitionScheduler.nextReviewDate(10, AUG_10));
    }

    @Test
    @DisplayName("首次入队当天即可复习")
    void firstReviewDate() {
        assertEquals(AUG_10, SpacedRepetitionScheduler.firstReviewDate(AUG_10));
    }

    @Test
    @DisplayName("存量数据迁移：旧 stage 折算为 1/2/4/7/15 天，越界取最后一档")
    void stabilityFromLegacyStage() {
        assertEquals(1, SpacedRepetitionScheduler.stabilityFromLegacyStage(0), DELTA);
        assertEquals(2, SpacedRepetitionScheduler.stabilityFromLegacyStage(1), DELTA);
        assertEquals(4, SpacedRepetitionScheduler.stabilityFromLegacyStage(2), DELTA);
        assertEquals(7, SpacedRepetitionScheduler.stabilityFromLegacyStage(3), DELTA);
        assertEquals(15, SpacedRepetitionScheduler.stabilityFromLegacyStage(4), DELTA);
        assertEquals(15, SpacedRepetitionScheduler.stabilityFromLegacyStage(99), DELTA);
    }

    @Test
    @DisplayName("毕业判定：间隔满 180 天才毕业，差一天不毕业")
    void isGraduated() {
        assertFalse(SpacedRepetitionScheduler.isGraduated(179));
        assertTrue(SpacedRepetitionScheduler.isGraduated(180));
        // 间隔上限 365 天，稳定度再大也按 365 算，仍然是毕业
        assertTrue(SpacedRepetitionScheduler.isGraduated(1000));
    }

    @Test
    @DisplayName("毕业判定不接受非正稳定度")
    void isGraduated_rejectsInvalidStability() {
        assertThrows(IllegalArgumentException.class,
                () -> SpacedRepetitionScheduler.isGraduated(0));
    }
}
