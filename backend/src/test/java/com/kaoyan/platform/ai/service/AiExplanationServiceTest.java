package com.kaoyan.platform.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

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
    @DisplayName("配额不足提前返回时：立即释放已获取的去重锁与活跃流号牌")
    void releasesLockWhenQuotaExhausted() {
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(record("B"));
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(USER_ID));
        when(quotaService.tryAcquireExplainLock(USER_ID, RECORD_ID)).thenReturn("tok-1");
        when(quotaService.tryConsume(USER_ID)).thenReturn(null);

        service.doStream(RECORD_ID, USER_ID, new SseEmitter());

        verify(quotaService).releaseExplainLock(USER_ID, RECORD_ID, "tok-1");
        assertEquals(8, service.availableLlmStreamPermits());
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
        assertEquals(8, service.availableLlmStreamPermits());
    }

    @Test
    @DisplayName("在途活跃大模型流打满时：新请求免扣配额直接拒绝，缓存命中仍正常放行，流结束后幂等归还号牌")
    void activeLlmStreamPermitsCapConcurrencyAndReleaseIdempotently() {
        AiExplanationService cappedService = new AiExplanationService(
                practiceRecordMapper, questionMapper, knowledgePointMapper, aiExplanationMapper,
                quotaService, properties, currentUser, new ObjectMapper(), aiChatClient, 1);

        // 构造一个受控的流式响应：先保持打开占用唯一号牌，随后手动推送 [DONE] 结束
        Sinks.Many<DataBuffer> upstreamSink = Sinks.many().unicast().onBackpressureBuffer();
        WebClient stubWebClient = WebClient.builder()
                .exchangeFunction(req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_EVENT_STREAM_VALUE)
                        .body(upstreamSink.asFlux())
                        .build()))
                .build();
        when(aiChatClient.webClient(anyString(), anyString())).thenReturn(stubWebClient);
        when(aiChatClient.completionsUrl(anyString())).thenReturn("https://api.example.com/v1/chat/completions");

        // 请求 1：占满唯一 1 张活跃流号牌
        PracticeRecord r1 = record("B");
        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(r1);
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(USER_ID));
        when(questionMapper.selectKpIds(QUESTION_ID)).thenReturn(List.of());
        when(quotaService.tryAcquireExplainLock(USER_ID, RECORD_ID)).thenReturn("tok-active");
        when(quotaService.tryConsume(USER_ID)).thenReturn(new AiQuotaService.QuotaTicket(
                AiQuotaService.Pool.FREE, LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 15)));

        cappedService.doStream(RECORD_ID, USER_ID, new SseEmitter());
        assertEquals(0, cappedService.availableLlmStreamPermits());

        // 请求 2：并发已满，应释放锁且绝不扣配额
        Long secondRecordId = 12L;
        PracticeRecord r2 = new PracticeRecord();
        r2.setId(secondRecordId);
        r2.setUserId(USER_ID);
        r2.setQuestionId(QUESTION_ID);
        r2.setSubmittedAnswer("C");
        r2.setSubmittedAt(LocalDateTime.of(2026, 10, 19, 10, 5));
        when(practiceRecordMapper.selectById(secondRecordId)).thenReturn(r2);
        when(quotaService.tryAcquireExplainLock(USER_ID, secondRecordId)).thenReturn("tok-overflow");

        cappedService.doStream(secondRecordId, USER_ID, new SseEmitter());

        verify(quotaService).releaseExplainLock(USER_ID, secondRecordId, "tok-overflow");
        verify(quotaService).tryConsume(USER_ID); // 只被请求 1 调过一次
        assertEquals(0, cappedService.availableLlmStreamPermits());

        // 请求 3：命中公共缓存时无需号牌，仍可立即放行
        Long cachedRecordId = 13L;
        Long publicQuestionId = 6L;
        PracticeRecord r3 = new PracticeRecord();
        r3.setId(cachedRecordId);
        r3.setUserId(USER_ID);
        r3.setQuestionId(publicQuestionId);
        r3.setSubmittedAnswer("A");
        r3.setSubmittedAt(LocalDateTime.of(2026, 10, 19, 10, 10));
        Question publicQ = question(null);
        publicQ.setId(publicQuestionId);
        when(practiceRecordMapper.selectById(cachedRecordId)).thenReturn(r3);
        when(questionMapper.selectById(publicQuestionId)).thenReturn(publicQ);
        when(aiExplanationMapper.selectPublicContent(publicQuestionId, "")).thenReturn("缓存命中讲解");

        cappedService.doStream(cachedRecordId, USER_ID, new SseEmitter());
        assertEquals(0, cappedService.availableLlmStreamPermits());

        // 请求 1 正常结束：释放锁并幂等归还 1 张号牌（不会多还成 2）
        DefaultDataBufferFactory bufferFactory = new DefaultDataBufferFactory();
        upstreamSink.tryEmitNext(bufferFactory.wrap(
                "data: {\"choices\":[{\"delta\":{\"content\":\"思路\"}}]}\n\ndata: [DONE]\n\n"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        upstreamSink.tryEmitComplete();

        verify(quotaService).releaseExplainLock(USER_ID, RECORD_ID, "tok-active");
        assertEquals(1, cappedService.availableLlmStreamPermits());
    }

    @Test
    @DisplayName("公共题并发未命中缓存：首请求开广播流，晚到订阅者自动回放历史分片并实时同步接收，零阻塞零重复扣费")
    void concurrentPublicExplanationSharesSingleLlmStreamViaReplaySink() {
        AiExplanationService cappedService = new AiExplanationService(
                practiceRecordMapper, questionMapper, knowledgePointMapper, aiExplanationMapper,
                quotaService, properties, currentUser, new ObjectMapper(), aiChatClient, 1);

        Sinks.Many<DataBuffer> upstreamSink = Sinks.many().unicast().onBackpressureBuffer();
        WebClient stubWebClient = WebClient.builder()
                .exchangeFunction(req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_EVENT_STREAM_VALUE)
                        .body(upstreamSink.asFlux())
                        .build()))
                .build();
        when(aiChatClient.webClient(anyString(), anyString())).thenReturn(stubWebClient);
        when(aiChatClient.completionsUrl(anyString())).thenReturn("https://api.example.com/v1/chat/completions");

        // 两位不同用户同时点同一道未预热公共题
        Long followerUserId = 99L;
        Long followerRecordId = 22L;
        PracticeRecord leaderRecord = record("B");
        PracticeRecord followerRecord = new PracticeRecord();
        followerRecord.setId(followerRecordId);
        followerRecord.setUserId(followerUserId);
        followerRecord.setQuestionId(QUESTION_ID);
        followerRecord.setSubmittedAnswer("C");
        followerRecord.setSubmittedAt(LocalDateTime.of(2026, 10, 19, 10, 1));

        when(practiceRecordMapper.selectById(RECORD_ID)).thenReturn(leaderRecord);
        when(practiceRecordMapper.selectById(followerRecordId)).thenReturn(followerRecord);
        when(questionMapper.selectById(QUESTION_ID)).thenReturn(question(null));
        when(questionMapper.selectKpIds(QUESTION_ID)).thenReturn(List.of());
        when(aiExplanationMapper.selectPublicContent(QUESTION_ID, "")).thenReturn(null);
        // 仅首请求拿到题级锁，后到者拿不到锁直接挂载广播流
        when(quotaService.tryAcquirePublicExplainLock(QUESTION_ID))
                .thenReturn("pub-leader")
                .thenReturn(null);
        when(quotaService.tryConsumeGlobalOnly()).thenReturn(new AiQuotaService.QuotaTicket(
                AiQuotaService.Pool.GLOBAL_ONLY, LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 15)));

        // 1) 首请求发起流式生成，先吐出第一段字
        cappedService.doStream(RECORD_ID, USER_ID, new SseEmitter());
        assertEquals(0, cappedService.availableLlmStreamPermits());
        assertEquals(1, cappedService.activePublicStreamCount());

        DefaultDataBufferFactory bufferFactory = new DefaultDataBufferFactory();
        upstreamSink.tryEmitNext(bufferFactory.wrap(
                "data: {\"choices\":[{\"delta\":{\"content\":\"第一步：\"}}]}\n\n"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        // 2) 晚到的第二位用户挂上广播流（不占信号量、不扣配额、不阻塞）
        List<String> followerReceived = new ArrayList<>();
        SseEmitter followerEmitter = new SseEmitter() {
            @Override
            public void send(SseEventBuilder builder) throws IOException {
                for (ResponseBodyEmitter.DataWithMediaType item : builder.build()) {
                    followerReceived.add(String.valueOf(item.getData()));
                }
            }
        };
        cappedService.doStream(followerRecordId, followerUserId, followerEmitter);
        assertEquals(0, cappedService.availableLlmStreamPermits());

        // 3) 首请求继续吐完剩余内容并结束
        upstreamSink.tryEmitNext(bufferFactory.wrap(
                "data: {\"choices\":[{\"delta\":{\"content\":\"洛必达法则\"}}]}\n\ndata: [DONE]\n\n"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        upstreamSink.tryEmitComplete();

        // 断言：晚到用户完整收到历史回放分片 + 实时分片 + 结束哨兵
        String merged = String.join("", followerReceived);
        assertTrue(merged.contains("第一步："), "应自动回放加入前已吐出的分片");
        assertTrue(merged.contains("洛必达法则"), "应实时收到后续分片");
        assertTrue(merged.contains("[DONE]"), "应在主流结束后正常收尾");

        // 断言：只调用一次上游、只扣一次全站预算、收尾后广播流与信号量全数清理无泄漏
        verify(aiChatClient).webClient(anyString(), anyString());
        verify(quotaService).tryConsumeGlobalOnly();
        verify(quotaService, never()).tryConsume(anyLong());
        verify(aiExplanationMapper).upsertPublic(QUESTION_ID, "", "第一步：洛必达法则", "deepseek-chat");
        verify(quotaService).releasePublicExplainLock(QUESTION_ID, "pub-leader");
        assertEquals(0, cappedService.activePublicStreamCount());
        assertEquals(1, cappedService.availableLlmStreamPermits());
    }
}
