package com.kaoyan.platform.review.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import com.kaoyan.platform.common.support.CurrentUser;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import com.kaoyan.platform.review.entity.ReviewSchedule;
import com.kaoyan.platform.review.mapper.ReviewScheduleMapper;
import com.kaoyan.platform.review.vo.ReviewStatsVO;
import com.kaoyan.platform.review.vo.ReviewTaskVO;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * 复习队列业务层测试：Mock 掉 Mapper 与当前用户，只验证"决定"是否正确
 * （推不推进、算不算毕业、该不该抛错），不连库、不碰系统时间。
 *
 * 时间钉在 2026-11-15（周日），所有"今天/明天"的断言都以它为基准，
 * 避免用例在跨天、跨时区时随机失败。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("复习队列业务")
class ReviewServiceImplTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 15);
    private static final Long USER_ID = 7L;

    @Mock
    private ReviewScheduleMapper reviewScheduleMapper;
    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private CurrentUser currentUser;

    private ReviewServiceImpl service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(
                LocalDateTime.of(2026, 11, 15, 10, 0).atZone(ZONE).toInstant(), ZONE);
        service = new ReviewServiceImpl(reviewScheduleMapper, questionMapper, currentUser, clock);
    }

    private ReviewSchedule schedule(int stage, double difficulty, double stability, LocalDate nextDate) {
        ReviewSchedule schedule = new ReviewSchedule();
        schedule.setId(1L);
        schedule.setUserId(USER_ID);
        schedule.setQuestionId(42L);
        schedule.setStatus(ReviewSchedule.STATUS_ACTIVE);
        schedule.setStage(stage);
        schedule.setDifficulty(difficulty);
        schedule.setStability(stability);
        schedule.setNextReviewDate(nextDate);
        return schedule;
    }

    private Question question(long id, String content) {
        Question question = new Question();
        question.setId(id);
        question.setType(1);
        question.setContent(content);
        question.setOptions("[\"A\",\"B\"]");
        question.setDifficulty(2);
        question.setAnswer("A");
        question.setAnalysis("解析");
        return question;
    }

    // ---------------- 今日复习 ----------------

    @Test
    @DisplayName("今日无到期任务时不查题库")
    void todayList_emptyQueue() {
        when(currentUser.getUserId()).thenReturn(USER_ID);
        when(reviewScheduleMapper.selectDue(USER_ID, TODAY)).thenReturn(List.of());

        assertTrue(service.todayList().isEmpty());
        // 没有 questionId 可查，不该产生一次无意义的 IN () 查询
        verify(questionMapper, never()).selectByIds(any());
    }

    @Test
    @DisplayName("今日复习带出题干与答案，题目被删时降级为空内容")
    void todayList_joinsQuestions() {
        ReviewSchedule alive = schedule(1, 5, 2, TODAY);
        ReviewSchedule missing = schedule(0, 5, 1, TODAY);
        missing.setId(2L);
        missing.setQuestionId(99L);
        when(currentUser.getUserId()).thenReturn(USER_ID);
        when(reviewScheduleMapper.selectDue(USER_ID, TODAY)).thenReturn(List.of(alive, missing));
        when(questionMapper.selectByIds(List.of(42L, 99L))).thenReturn(List.of(question(42L, "求极限")));

        List<ReviewTaskVO> tasks = service.todayList();

        assertEquals(2, tasks.size());
        assertEquals("求极限", tasks.get(0).getContent());
        assertEquals("A", tasks.get(0).getAnswer());
        assertNull(tasks.get(1).getContent(), "题目缺失时仍要展示记录，避免整页崩掉");
    }

    @Test
    @DisplayName("已逾期标记：到期日早于今天为 true")
    void todayList_marksOverdue() {
        ReviewSchedule overdue = schedule(1, 5, 2, TODAY.minusDays(3));
        when(currentUser.getUserId()).thenReturn(USER_ID);
        when(reviewScheduleMapper.selectDue(USER_ID, TODAY)).thenReturn(List.of(overdue));
        when(questionMapper.selectByIds(List.of(42L))).thenReturn(List.of(question(42L, "题干")));

        assertTrue(service.todayList().get(0).getOverdue());
    }

    // ---------------- 提交复习结果 ----------------

    @Test
    @DisplayName("记录不存在 → NOT_FOUND")
    void submitResult_notFound() {
        when(reviewScheduleMapper.selectById(1L)).thenReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.submitResult(1L, true));
        assertEquals(ErrorCode.NOT_FOUND, e.getErrorCode());
    }

    @Test
    @DisplayName("别人的记录与不存在的记录报同一种错，避免探测他人 id")
    void submitResult_otherUsersRecord() {
        ReviewSchedule others = schedule(1, 5, 2, TODAY);
        others.setUserId(8L);
        when(reviewScheduleMapper.selectById(1L)).thenReturn(others);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.submitResult(1L, true));
        assertEquals(ErrorCode.NOT_FOUND, e.getErrorCode());
    }

    @Test
    @DisplayName("已完成的记录不能再提交")
    void submitResult_alreadyDone() {
        ReviewSchedule done = schedule(5, 5, 2, TODAY);
        done.setStatus(ReviewSchedule.STATUS_DONE);
        when(reviewScheduleMapper.selectById(1L)).thenReturn(done);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.submitResult(1L, true));
        assertEquals(ErrorCode.NOT_FOUND, e.getErrorCode());
    }

    @Test
    @DisplayName("未到复习日期不能提前提交")
    void submitResult_tooEarly() {
        ReviewSchedule future = schedule(1, 5, 2, TODAY.plusDays(2));
        when(reviewScheduleMapper.selectById(1L)).thenReturn(future);
        when(currentUser.getUserId()).thenReturn(USER_ID);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.submitResult(1L, true));
        assertEquals(ErrorCode.PARAM_ERROR, e.getErrorCode());
        verify(reviewScheduleMapper, never()).updateProgress(any());
    }

    @Test
    @DisplayName("记住：稳定度上升、难度下降、stage 推进、下次日期在未来")
    void submitResult_remembered() {
        ReviewSchedule schedule = schedule(1, 5, 1, TODAY);
        schedule.setLastReviewDate(TODAY.minusDays(1));
        when(reviewScheduleMapper.selectById(1L)).thenReturn(schedule);
        when(currentUser.getUserId()).thenReturn(USER_ID);
        when(reviewScheduleMapper.updateProgress(any())).thenReturn(1);

        service.submitResult(1L, true);

        ArgumentCaptor<ReviewSchedule> captor = ArgumentCaptor.forClass(ReviewSchedule.class);
        verify(reviewScheduleMapper).updateProgress(captor.capture());
        ReviewSchedule updated = captor.getValue();
        assertTrue(updated.getStability() > 1, "记住后稳定度必须增长");
        assertTrue(updated.getDifficulty() < 5, "记住后难度应下降");
        assertEquals(2, updated.getStage());
        assertEquals(ReviewSchedule.STATUS_ACTIVE, updated.getStatus());
        assertTrue(updated.getNextReviewDate().isAfter(TODAY));
        assertEquals(TODAY, updated.getLastReviewDate());
    }

    @Test
    @DisplayName("忘记：稳定度回退、难度上调、阶段清零")
    void submitResult_forgotten() {
        ReviewSchedule schedule = schedule(3, 5, 10, TODAY);
        schedule.setLastReviewDate(TODAY.minusDays(10));
        when(reviewScheduleMapper.selectById(1L)).thenReturn(schedule);
        when(currentUser.getUserId()).thenReturn(USER_ID);
        when(reviewScheduleMapper.updateProgress(any())).thenReturn(1);

        service.submitResult(1L, false);

        ArgumentCaptor<ReviewSchedule> captor = ArgumentCaptor.forClass(ReviewSchedule.class);
        verify(reviewScheduleMapper).updateProgress(captor.capture());
        ReviewSchedule updated = captor.getValue();
        assertTrue(updated.getStability() < 10, "忘记后稳定度必须回退");
        assertTrue(updated.getDifficulty() > 5, "忘记后难度应上调");
        assertEquals(0, updated.getStage(), "忘记后从头开始");
        assertEquals(ReviewSchedule.STATUS_ACTIVE, updated.getStatus());
    }

    @Test
    @DisplayName("稳定度反推间隔达到 180 天 → 直接毕业，不再排下次日期")
    void submitResult_graduatesByStability() {
        ReviewSchedule schedule = schedule(2, 5, 200, TODAY);
        schedule.setLastReviewDate(TODAY.minusDays(200));
        when(reviewScheduleMapper.selectById(1L)).thenReturn(schedule);
        when(currentUser.getUserId()).thenReturn(USER_ID);
        when(reviewScheduleMapper.updateProgress(any())).thenReturn(1);

        service.submitResult(1L, true);

        ArgumentCaptor<ReviewSchedule> captor = ArgumentCaptor.forClass(ReviewSchedule.class);
        verify(reviewScheduleMapper).updateProgress(captor.capture());
        ReviewSchedule updated = captor.getValue();
        assertEquals(ReviewSchedule.STATUS_DONE, updated.getStatus());
        assertNotNull(updated.getCompletedAt(), "毕业时必须记录完成时间");
        assertEquals(TODAY, LocalDate.ofInstant(updated.getCompletedAt().atZone(ZONE).toInstant(), ZONE));
    }

    @Test
    @DisplayName("并发重复提交：写回影响 0 行时抛错提示刷新")
    void submitResult_concurrentConflict() {
        ReviewSchedule schedule = schedule(1, 5, 1, TODAY);
        schedule.setLastReviewDate(TODAY.minusDays(1));
        when(reviewScheduleMapper.selectById(1L)).thenReturn(schedule);
        when(currentUser.getUserId()).thenReturn(USER_ID);
        when(reviewScheduleMapper.updateProgress(any())).thenReturn(0);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.submitResult(1L, true));
        assertEquals(ErrorCode.PARAM_ERROR, e.getErrorCode());
    }

    // ---------------- 答错入队 ----------------

    @Test
    @DisplayName("答错入队：今天到期、初始难度与稳定度")
    void enqueueIfWrong_usesInitialState() {
        service.enqueueIfWrong(USER_ID, 42L);

        verify(reviewScheduleMapper).upsertActive(USER_ID, 42L, TODAY, 5.0, 1.0);
    }

    // ---------------- 统计 ----------------

    @Test
    @DisplayName("今日到期超过 200 条时，用 dueRemaining 告诉前端还有多少没展示")
    void stats_dueRemaining() {
        when(currentUser.getUserId()).thenReturn(USER_ID);
        when(reviewScheduleMapper.countActive(USER_ID)).thenReturn(300L);
        when(reviewScheduleMapper.countDue(USER_ID, TODAY)).thenReturn(250L);
        when(reviewScheduleMapper.countCompleted(USER_ID)).thenReturn(12L);
        when(reviewScheduleMapper.selectStageCounts(USER_ID)).thenReturn(List.of());

        ReviewStatsVO stats = service.stats();

        assertEquals(250, stats.getDueToday());
        assertEquals(50, stats.getDueRemaining());
        assertEquals(300L, stats.getActiveTotal());
        assertEquals(12L, stats.getCompletedTotal());
    }
}
