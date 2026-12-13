package com.kaoyan.platform.report.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.kaoyan.platform.common.support.CurrentUser;
import com.kaoyan.platform.practice.mapper.PracticeRecordMapper;
import com.kaoyan.platform.question.mapper.KnowledgePointMapper;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import com.kaoyan.platform.report.vo.LearningOverviewVO;
import com.kaoyan.platform.review.service.ReviewService;
import com.kaoyan.platform.review.vo.ReviewStatsVO;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("学习总览分析")
class LearningOverviewServiceTest {

    @Mock
    private PracticeRecordMapper practiceRecordMapper;
    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private KnowledgePointMapper knowledgePointMapper;
    @Mock
    private ReviewService reviewService;
    @Mock
    private CurrentUser currentUser;

    private LearningOverviewService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-19T12:00:00Z"), ZoneOffset.UTC);
        service = new LearningOverviewService(practiceRecordMapper, questionMapper,
                knowledgePointMapper, reviewService, currentUser, clock);
    }

    @Test
    @DisplayName("新用户无练习记录：返回引导建议而不抛不可变列表修改异常")
    void emptyRecordsReturnsStarterSuggestionWithoutCrashing() {
        when(currentUser.getUserId()).thenReturn(1L);
        when(practiceRecordMapper.selectByUserAndDateRange(eq(1L), any(), any()))
                .thenReturn(List.of());
        when(reviewService.stats()).thenReturn(new ReviewStatsVO());

        LearningOverviewVO vo = service.overview(30);

        assertEquals(1, vo.getSuggestions().size());
        assertEquals("还没有练习数据", vo.getSuggestions().get(0).getTitle());
    }
}
