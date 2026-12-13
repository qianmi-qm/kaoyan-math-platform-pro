package com.kaoyan.platform.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaoyan.platform.ai.config.AiProperties;
import com.kaoyan.platform.ai.entity.AiExplanation;
import com.kaoyan.platform.ai.mapper.AiExplanationMapper;
import com.kaoyan.platform.ai.support.AnswerFingerprint;
import com.kaoyan.platform.ai.vo.PublicExplanationWarmupVO;
import com.kaoyan.platform.common.support.CurrentUser;
import com.kaoyan.platform.practice.entity.PracticeRecord;
import com.kaoyan.platform.practice.mapper.PracticeRecordMapper;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.KnowledgePointMapper;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * AI 讲解缓存与预热：重点保证「命中缓存不扣配额」这条省钱规则不被改回去。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AI 讲解共享缓存")
class AiExplanationServiceTest {

    private static final Long USER_ID = 7L;
    private static final Long RECORD_ID = 11L;
    private static final Long QUESTION_ID = 5L;

    @Mock
    private PracticeRecordMapper practiceRecordMapper;
    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private KnowledgePointMapper knowledgePointMapper;
    @Mock
    private AiExplanationMapper aiExplanationMapper;
    @Mock
    private AiQuotaService quotaService;
    @Mock
    private CurrentUser currentUser;
    @Mock
    private AiChatClient aiChatClient;

    private AiExplanationService service;
    private AiProperties properties;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.setBaseUrl("https://api.example.com/v1");
        properties.setApiKey("test-key");
        service = new AiExplanationService(practiceRecordMapper, questionMapper,
                knowledgePointMapper, aiExplanationMapper, quotaService, properties,
                currentUser, new ObjectMapper(), aiChatClient);
    }

    private PracticeRecord record(String submittedAnswer) {
        PracticeRecord record = new PracticeRecord();
        record.setId(RECORD_ID);
        record.setUserId(USER_ID);
        record.setQuestionId(QUESTION_ID);
        record.setSubmittedAnswer(submittedAnswer);
        record.setSubmittedAt(LocalDateTime.of(2026, 10, 19, 10, 0));
        return record;
    }

    private Question question(Long ownerId) {
        Question question = new Question();
        question.setId(QUESTION_ID);
        question.setType(1);
        question.setContent("求极限");
        question.setAnswer("A");
        question.setAnalysis("参考解析");
        question.setDifficulty(2);
        question.setOwnerId(ownerId);
        return question;
    }

    @Test
    @DisplayName("公共题命中共享缓存：直接返回，不扣配额、不写用户缓存")
    void publicCacheHitDoesNotConsumeQuota() {
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(record("B"));
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(null));
        when(aiExplanationMapper.selectPublicContent(QUESTION_ID, "")).thenReturn("共享讲解");

        service.doStream(RECORD_ID, USER_ID, new SseEmitter());

        verify(quotaService, never()).tryConsume(anyLong());
        verify(quotaService, never()).refund(anyLong(), any());
        verify(aiExplanationMapper, never())
                .selectByUserQuestionAndAnswer(anyLong(), anyLong(), anyString());
        verify(aiExplanationMapper, never()).upsert(any());
    }

    @Test
    @DisplayName("命中用户级缓存：同样不扣配额")
    void userCacheHitDoesNotConsumeQuota() {
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(record("B"));
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(USER_ID));
        AiExplanation cached = new AiExplanation();
        cached.setContent("之前的讲解");
        when(aiExplanationMapper.selectByUserQuestionAndAnswer(
                USER_ID, QUESTION_ID, AnswerFingerprint.hash("B"))).thenReturn(cached);

        service.doStream(RECORD_ID, USER_ID, new SseEmitter());

        verify(quotaService, never()).tryConsume(anyLong());
    }

    @Test
    @DisplayName("预热：未命中时生成讲解并写入公共缓存，不扣任何用户配额")
    void warmupGeneratesAndWritesPublicCache() throws Exception {
        when(questionMapper.selectPublicWithoutExplanation(5))
                .thenReturn(List.of(question(null)));
        when(questionMapper.selectKpIds(QUESTION_ID)).thenReturn(List.of());
        when(aiChatClient.postJson(anyString(), anyString(), any(), any())).thenReturn(
                new ObjectMapper().readTree(
                        "{\"choices\":[{\"message\":{\"content\":\"预热讲解\"}}]}"));

        PublicExplanationWarmupVO result = service.warmup(5);

        assertEquals(1, result.getGenerated());
        assertEquals(0, result.getFailed());
        verify(aiExplanationMapper).upsertPublic(QUESTION_ID, "", "预热讲解", "deepseek-chat");
        verify(quotaService, never()).tryConsume(anyLong());
    }

    @Test
    @DisplayName("预热开关关闭：整批跳过，不调模型")
    void warmupSkippedWhenPublicCacheDisabled() {
        properties.getPublicCache().setEnabled(false);
        when(questionMapper.selectPublicWithoutExplanation(20))
                .thenReturn(List.of(question(null)));

        PublicExplanationWarmupVO result = service.warmup(20);

        assertEquals(0, result.getGenerated());
        assertEquals(1, result.getSkipped());
        verify(aiChatClient, never()).postJson(anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("公共题正在被别人生成：后到者等待共享缓存后免费返回，不扣配额")
    void publicQuestionWaitsForConcurrentGeneration() {
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(record("B"));
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(null));
        // 首次查询还没有共享讲解，轮询等待后命中别人刚写入的结果
        when(aiExplanationMapper.selectPublicContent(QUESTION_ID, ""))
                .thenReturn(null)
                .thenReturn("别人生成的讲解");
        when(quotaService.tryAcquirePublicExplainLock(QUESTION_ID)).thenReturn(null);

        service.doStream(RECORD_ID, USER_ID, new SseEmitter());

        verify(quotaService, never()).tryConsume(anyLong());
        verify(quotaService, never()).refund(anyLong(), any());
        verify(quotaService, never()).releasePublicExplainLock(anyLong(), anyString());
        verify(aiExplanationMapper, never()).upsert(any());
    }

    @Test
    @DisplayName("个人题重复请求：拿不到锁直接拒绝，不扣配额")
    void privateQuestionRejectedWhenLocked() {
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(record("B"));
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(USER_ID));
        when(quotaService.tryAcquireExplainLock(USER_ID, RECORD_ID)).thenReturn(null);

        service.doStream(RECORD_ID, USER_ID, new SseEmitter());

        verify(quotaService, never()).tryConsume(anyLong());
    }

    @Test
    @DisplayName("配额不足提前返回时：立即释放已获取的去重锁")
    void releasesLockWhenQuotaExhausted() {
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(record("B"));
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(USER_ID));
        when(quotaService.tryAcquireExplainLock(USER_ID, RECORD_ID)).thenReturn("tok-1");
        when(quotaService.tryConsume(USER_ID)).thenReturn(null);

        service.doStream(RECORD_ID, USER_ID, new SseEmitter());

        verify(quotaService).releaseExplainLock(USER_ID, RECORD_ID, "tok-1");
    }

    @Test
    @DisplayName("抢到公共题锁后二次查缓存命中：不扣配额且立即放锁")
    void doubleCheckPublicCacheReleasesLockWithoutConsumingQuota() {
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(record("B"));
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(null));
        when(aiExplanationMapper.selectPublicContent(QUESTION_ID, ""))
                .thenReturn(null)
                .thenReturn("刚写入的共享讲解");
        when(quotaService.tryAcquirePublicExplainLock(QUESTION_ID)).thenReturn("pub-tok");

        service.doStream(RECORD_ID, USER_ID, new SseEmitter());

        verify(quotaService, never()).tryConsume(anyLong());
        verify(quotaService).releasePublicExplainLock(QUESTION_ID, "pub-tok");
    }

    @Test
    @DisplayName("未提交答案的练习记录：禁止调 AI 讲解提前套答案，不扣配额不抢锁")
    void unsubmittedRecordRejectedWithoutConsumingQuota() {
        PracticeRecord unsubmitted = record(null);
        unsubmitted.setSubmittedAt(null);
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(unsubmitted);

        service.doStream(RECORD_ID, USER_ID, new SseEmitter());

        verify(questionMapper, never()).selectById(anyLong());
        verify(quotaService, never()).tryAcquirePublicExplainLock(anyLong());
        verify(quotaService, never()).tryAcquireExplainLock(anyLong(), anyLong());
        verify(quotaService, never()).tryConsume(anyLong());
        verify(quotaService, never()).tryConsumeGlobalOnly();
    }

    @Test
    @DisplayName("未预热公共题首次在线生成：只扣全站每日预算，绝不扣首个查看用户的个人池")
    void publicCacheMissConsumesGlobalOnlyNotPersonalQuota() {
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(record("B"));
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(null));
        when(aiExplanationMapper.selectPublicContent(QUESTION_ID, "")).thenReturn(null);
        when(quotaService.tryAcquirePublicExplainLock(QUESTION_ID)).thenReturn("pub-tok-2");
        when(quotaService.tryConsumeGlobalOnly()).thenReturn(null);

        service.doStream(RECORD_ID, USER_ID, new SseEmitter());

        verify(quotaService).tryConsumeGlobalOnly();
        verify(quotaService, never()).tryConsume(anyLong());
        verify(quotaService).releasePublicExplainLock(QUESTION_ID, "pub-tok-2");
    }
}
