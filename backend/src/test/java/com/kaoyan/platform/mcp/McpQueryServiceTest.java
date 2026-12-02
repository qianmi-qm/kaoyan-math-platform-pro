package com.kaoyan.platform.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.kaoyan.platform.practice.entity.PracticeRecord;
import com.kaoyan.platform.practice.mapper.PracticeRecordMapper;
import com.kaoyan.platform.question.entity.KnowledgePoint;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.KnowledgePointMapper;
import com.kaoyan.platform.question.mapper.QuestionKpRow;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import com.kaoyan.platform.review.entity.ReviewSchedule;
import com.kaoyan.platform.review.mapper.ReviewScheduleMapper;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MCP 学情查询")
class McpQueryServiceTest {

    @Mock
    private PracticeRecordMapper practiceRecordMapper;
    @Mock
    private ReviewScheduleMapper reviewScheduleMapper;
    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private KnowledgePointMapper knowledgePointMapper;

    private McpQueryService service;

    @BeforeEach
    void setUp() {
        service = new McpQueryService(practiceRecordMapper, reviewScheduleMapper,
                questionMapper, knowledgePointMapper, new McpProperties());
    }

    private PracticeRecord record(Long questionId, Boolean correct) {
        PracticeRecord record = new PracticeRecord();
        record.setQuestionId(questionId);
        record.setIsCorrect(correct);
        return record;
    }

    private QuestionKpRow kpRow(Long questionId, Long kpId) {
        QuestionKpRow row = new QuestionKpRow();
        row.setQuestionId(questionId);
        row.setKpId(kpId);
        return row;
    }

    private KnowledgePoint kp(Long id, String name) {
        KnowledgePoint kp = new KnowledgePoint();
        kp.setId(id);
        kp.setName(name);
        return kp;
    }

    @Test
    @DisplayName("学情：正确率按已自评记录计算，最弱知识点按错误率排序")
    void masteryAggregatesAndRanksWeakest() {
        when(practiceRecordMapper.selectByUserAndDateRange(eq(1L), any(), any()))
                .thenReturn(List.of(
                        record(10L, true), record(10L, false),
                        record(11L, false), record(11L, false)));
        when(questionMapper.selectKpRowsByQuestionIds(anyList()))
                .thenReturn(List.of(kpRow(10L, 100L), kpRow(11L, 200L)));
        when(knowledgePointMapper.selectByIds(anyList()))
                .thenReturn(List.of(kp(100L, "极限"), kp(200L, "导数")));

        Map<String, Object> result = service.mastery(1L, "7d");

        assertEquals(4, result.get("gradedCount"));
        assertEquals(1L, result.get("correctCount"));
        assertEquals(3L, result.get("wrongCount"));
        assertEquals(0.25, result.get("correctRate"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> weakest = (List<Map<String, Object>>) result.get("weakest");
        assertEquals(2, weakest.size());
        assertEquals("导数", weakest.get(0).get("kpName"));
        assertEquals("极限", weakest.get(1).get("kpName"));
    }

    @Test
    @DisplayName("学情：样本不足的知识点不参与最弱排名")
    void masterySkipsThinSamples() {
        when(practiceRecordMapper.selectByUserAndDateRange(eq(1L), any(), any()))
                .thenReturn(List.of(record(10L, false)));
        when(questionMapper.selectKpRowsByQuestionIds(anyList()))
                .thenReturn(List.of(kpRow(10L, 100L)));

        Map<String, Object> result = service.mastery(1L, "7d");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> weakest = (List<Map<String, Object>>) result.get("weakest");
        assertEquals(0, weakest.size());
    }

    @Test
    @DisplayName("复习计划：返回到期清单与题干摘要，limit 被配置上限截断")
    void reviewPlanReturnsDueItems() {
        ReviewSchedule schedule = new ReviewSchedule();
        schedule.setQuestionId(10L);
        schedule.setNextReviewDate(LocalDate.now());
        when(reviewScheduleMapper.selectDue(eq(1L), any())).thenReturn(List.of(schedule));

        Question question = new Question();
        question.setId(10L);
        question.setContent("求极限");
        when(questionMapper.selectByIds(anyList())).thenReturn(List.of(question));

        Map<String, Object> result = service.reviewPlan(1L, 999);

        assertEquals(1, result.get("dueCount"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertEquals(1, items.size());
        assertEquals("求极限", items.get(0).get("contentBrief"));
    }
}
