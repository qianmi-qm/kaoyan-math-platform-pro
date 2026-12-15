package com.kaoyan.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaoyan.platform.ai.config.AiProperties;
import com.kaoyan.platform.ai.entity.AiExplanation;
import com.kaoyan.platform.ai.mapper.AiExplanationMapper;
import com.kaoyan.platform.ai.support.AnswerFingerprint;
import com.kaoyan.platform.ai.vo.PublicExplanationWarmupVO;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.support.CurrentUser;
import com.kaoyan.platform.practice.entity.PracticeRecord;
import com.kaoyan.platform.practice.mapper.PracticeRecordMapper;
import com.kaoyan.platform.question.entity.KnowledgePoint;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.KnowledgePointMapper;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.publisher.Sinks;

/**
 * 错题 AI 讲解：优先读已生成讲解 → 无 key/关闭时降级解析文本 → 否则调 OpenAI 兼容 SSE。
 * 讲解成功落库，同一用户同一题同一答案二次查看不再消耗 token。
 */
@Service
public class AiExplanationService {

    private static final Logger log = LoggerFactory.getLogger(AiExplanationService.class);
    private static final String DONE = "[DONE]";
    /**
     * 公共题讲解与「谁答错了什么」无关，统一用空串作为共享缓存键（表默认值也是 ''）。
     * 这样一道公共题只需要生成一次，所有用户都能免配额命中。
     */
    private static final String PUBLIC_ANSWER_HASH = "";
    /** 预热单次最多 50 题、每题间隔 200ms，避免把上游限流打爆 */
    private static final int WARMUP_MAX_LIMIT = 50;
    private static final long WARMUP_SLEEP_MILLIS = 200L;
    /** 在途活跃大模型流并发上限：与线程池解耦，避免异步订阅释放线程后活跃长连接无界堆积 */
    private static final int DEFAULT_MAX_ACTIVE_LLM_STREAMS = 8;

    private final PracticeRecordMapper practiceRecordMapper;
    private final QuestionMapper questionMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final AiExplanationMapper aiExplanationMapper;
    private final AiQuotaService quotaService;
    private final AiProperties properties;
    private final CurrentUser currentUser;
    private final ObjectMapper objectMapper;
    private final AiChatClient aiChatClient;
    /**
     * 显式线程池：核心 4、最大 8、队列 32，队列满直接拒绝。
     * 原来的 newFixedThreadPool 是无界队列，第 5 个用户起会无限排队，
     * SSE 已连上却长时间没有数据；这里拒绝后立刻回一条 error 事件。
     */
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(
            4, 8, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32),
            runnable -> {
                Thread thread = new Thread(runnable, "ai-explain");
                thread.setDaemon(true);
                return thread;
            },
            new ThreadPoolExecutor.AbortPolicy());
    private final Semaphore llmStreamPermits;
    /**
     * 单机公共题在途生成广播流花名册（Singleflight 合流）：
     * 同一道未缓存公共题并发进来时，首请求开启带历史回放的广播流，其余请求异步订阅共享同一份输出，
     * 彻底消除线程池休眠轮询与数据库读压；总条目数受 llmStreamPermits(8) 严格封顶。
     */
    private final ConcurrentHashMap<Long, Sinks.Many<String>> publicStreams = new ConcurrentHashMap<>();

    @Autowired
    public AiExplanationService(PracticeRecordMapper practiceRecordMapper,
                                QuestionMapper questionMapper,
                                KnowledgePointMapper knowledgePointMapper,
                                AiExplanationMapper aiExplanationMapper,
                                AiQuotaService quotaService,
                                AiProperties properties,
                                CurrentUser currentUser,
                                ObjectMapper objectMapper,
                                AiChatClient aiChatClient) {
        this(practiceRecordMapper, questionMapper, knowledgePointMapper, aiExplanationMapper,
                quotaService, properties, currentUser, objectMapper, aiChatClient,
                DEFAULT_MAX_ACTIVE_LLM_STREAMS);
    }

    /** 包可见：单测可注入更小的活跃流上限，确定性验证并发封顶与号牌归还 */
    AiExplanationService(PracticeRecordMapper practiceRecordMapper,
                         QuestionMapper questionMapper,
                         KnowledgePointMapper knowledgePointMapper,
                         AiExplanationMapper aiExplanationMapper,
                         AiQuotaService quotaService,
                         AiProperties properties,
                         CurrentUser currentUser,
                         ObjectMapper objectMapper,
                         AiChatClient aiChatClient,
                         int maxActiveLlmStreams) {
        this.practiceRecordMapper = practiceRecordMapper;
        this.questionMapper = questionMapper;
        this.knowledgePointMapper = knowledgePointMapper;
        this.aiExplanationMapper = aiExplanationMapper;
        this.quotaService = quotaService;
        this.properties = properties;
        this.currentUser = currentUser;
        this.objectMapper = objectMapper;
        this.aiChatClient = aiChatClient;
        this.llmStreamPermits = new Semaphore(Math.max(1, maxActiveLlmStreams));
    }

    public void stream(Long recordId, SseEmitter emitter) {
        // 在请求线程取当前用户；SecurityContext 默认不会传播到 ai-explain 线程池
        Long userId = currentUser.getUserId();
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> emitter.complete());
        try {
            executor.execute(() -> doStream(recordId, userId, emitter));
        } catch (RejectedExecutionException e) {
            // 排队已满：立刻告诉前端，而不是让 SSE 连接干等
            sendError(emitter, "当前排队人数过多，请稍后再试");
        }
    }

    /** 包可见：单测直接调用，避免依赖线程池调度带来的时序不确定 */
    void doStream(Long recordId, Long userId, SseEmitter emitter) {
        Runnable releaseLock = () -> {};
        try {
            PracticeRecord record = practiceRecordMapper.selectById(recordId);
            if (record == null || !record.getUserId().equals(userId)) {
                sendError(emitter, "做题记录不存在");
                return;
            }
            if (record.getSubmittedAt() == null) {
                sendError(emitter, "请先提交答案后再查看 AI 讲解");
                return;
            }
            Question question = questionMapper.selectById(record.getQuestionId());
            if (question == null) {
                sendError(emitter, "题目不存在");
                return;
            }

            boolean publicQuestion = question.getOwnerId() == null;
            boolean sharePublicCache = publicQuestion && properties.getPublicCache().isEnabled();
            // 公共题先查共享缓存：命中就免费返回，公共题库共享讲解没必要让每个用户各调一次模型
            if (sharePublicCache) {
                String shared = aiExplanationMapper.selectPublicContent(
                        question.getId(), PUBLIC_ANSWER_HASH);
                if (StringUtils.hasText(shared)) {
                    streamText(shared, emitter);
                    return;
                }
            }

            String answerHash = AnswerFingerprint.hash(record.getSubmittedAnswer());
            // 用户级缓存同样必须在扣配额之前查，否则「再看一遍」也会被扣次数
            AiExplanation cached = aiExplanationMapper.selectByUserQuestionAndAnswer(
                    userId, question.getId(), answerHash);
            if (cached != null && StringUtils.hasText(cached.getContent())) {
                streamText(cached.getContent(), emitter);
                return;
            }

            String fallback = buildFallback(question);
            if (!properties.isEnabled()
                    || !StringUtils.hasText(properties.getBaseUrl())
                    || !StringUtils.hasText(properties.getApiKey())) {
                streamText(fallback, emitter);
                return;
            }
            // 去重：公共题的共享讲解与用户无关，按题目加锁；个人题按「用户 + 做题记录」加锁。
            // 都放在缓存判定之后，命中缓存仍然免费返回。
            final String lockToken;
            if (sharePublicCache) {
                lockToken = quotaService.tryAcquirePublicExplainLock(question.getId());
                if (lockToken == null) {
                    // 别人正在生成：优先挂到本机在途广播流同步接收（支持历史回放、0 占线程池、0 轮询查库）
                    Sinks.Many<String> activeStream = publicStreams.get(question.getId());
                    if (activeStream != null) {
                        attachToPublicStream(activeStream, question, emitter);
                        return;
                    }
                    // 广播流刚收尾移除或由其他实例完成：再查一次共享缓存，命中直接免费返回，否则 0ms 快速失败
                    String shared = aiExplanationMapper.selectPublicContent(
                            question.getId(), PUBLIC_ANSWER_HASH);
                    if (StringUtils.hasText(shared)) {
                        streamText(shared, emitter);
                        return;
                    }
                    sendError(emitter, "这道题的讲解正在生成中，请稍候");
                    return;
                }
            } else {
                lockToken = quotaService.tryAcquireExplainLock(userId, recordId);
                if (lockToken == null) {
                    sendError(emitter, "这条讲解正在生成中，请稍候");
                    return;
                }
            }
            AtomicBoolean lockReleased = new AtomicBoolean(false);
            final Runnable acquiredRelease = () -> {
                if (lockReleased.compareAndSet(false, true)) {
                    if (sharePublicCache) {
                        quotaService.releasePublicExplainLock(question.getId(), lockToken);
                    } else {
                        quotaService.releaseExplainLock(userId, recordId, lockToken);
                    }
                }
            };
            releaseLock = acquiredRelease;
            emitter.onCompletion(acquiredRelease);

            // Double-Check：拿到公共题锁后再查一次共享缓存，防止前一个请求刚写库放锁导致的重复调用
            if (sharePublicCache) {
                String shared = aiExplanationMapper.selectPublicContent(
                        question.getId(), PUBLIC_ANSWER_HASH);
                if (StringUtils.hasText(shared)) {
                    acquiredRelease.run();
                    streamText(shared, emitter);
                    return;
                }
            }

            // 真正发起上游大模型流前先领活跃流号牌（放在扣配额之前，满载时免扣免退直接快速失败）；
            // 命中缓存的请求不会走到这里，因此慢模型不会堵住缓存命中路径。
            if (!llmStreamPermits.tryAcquire()) {
                acquiredRelease.run();
                sendError(emitter, "当前 AI 讲解并发已满，请稍后再试");
                return;
            }
            AtomicBoolean permitReleased = new AtomicBoolean(false);
            final Runnable releaseAll = () -> {
                if (permitReleased.compareAndSet(false, true)) {
                    llmStreamPermits.release();
                }
                acquiredRelease.run();
            };
            releaseLock = releaseAll;
            emitter.onCompletion(releaseAll);

            // 公共题首次在线生成只占全站每日兜底预算，不扣首个查看用户的个人池；
            // 个人题按正常流程扣减用户每周免费/扩展池
            AiQuotaService.QuotaTicket ticket = sharePublicCache
                    ? quotaService.tryConsumeGlobalOnly()
                    : quotaService.tryConsume(userId);
            if (ticket == null) {
                releaseAll.run();
                sendError(emitter, "本周免费次数已用完，输入兑换码可继续使用");
                return;
            }
            // 公共题共享讲解不掺入单个用户的错误答案，避免污染全站缓存
            String prompt = sharePublicCache
                    ? buildPrompt(question, null)
                    : buildPrompt(record, question);
            streamFromLlm(prompt, fallback, record, question,
                    answerHash, userId, ticket, sharePublicCache, releaseAll, emitter);
        } catch (BusinessException e) {
            releaseLock.run();
            // 全站额度耗尽等业务异常必须原样告知前端，不能被兜底文案覆盖成"暂时不可用"
            log.warn("AI 讲解被业务规则拦截: code={}, message={}", e.getErrorCode().getCode(), e.getMessage());
            sendError(emitter, e.getMessage());
        } catch (Exception e) {
            releaseLock.run();
            log.error("AI 讲解失败", e);
            sendError(emitter, "AI 讲解暂时不可用");
        }
    }

    private void streamFromLlm(String prompt, String fallback, PracticeRecord record,
                               Question question, String answerHash, Long userId,
                               AiQuotaService.QuotaTicket ticket, boolean sharePublicCache,
                               Runnable releaseLock, SseEmitter emitter) {
        StringBuilder answer = new StringBuilder();
        AtomicBoolean finished = new AtomicBoolean(false);
        AtomicBoolean refunded = new AtomicBoolean(false);
        String model = properties.getModel();

        Sinks.Many<String> publicSink = sharePublicCache
                ? Sinks.many().replay().all()
                : null;
        AtomicBoolean publicStreamClosed = new AtomicBoolean(false);
        if (publicSink != null) {
            publicStreams.put(question.getId(), publicSink);
        }

        BiConsumer<Boolean, Throwable> closePublicStream = (succeeded, err) -> {
            if (publicSink == null || !publicStreamClosed.compareAndSet(false, true)) {
                return;
            }
            publicStreams.remove(question.getId(), publicSink);
            synchronized (publicSink) {
                if (succeeded) {
                    publicSink.tryEmitComplete();
                } else {
                    publicSink.tryEmitError(err != null ? err : new IllegalStateException("AI 讲解已中断"));
                }
            }
        };

        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("stream", true);
        body.put("temperature", 0.3);
        body.put("messages", List.of(Map.of("role", "user", "content", prompt)));

        Runnable completeSuccessOrEmpty = () -> {
            try {
                if (answer.length() > 0) {
                    String content = answer.toString();
                    save(record, question, answerHash, content, model, sharePublicCache);
                    if (ticket.pool() != AiQuotaService.Pool.GLOBAL_ONLY) {
                        quotaService.addTokens(userId, ticket.weekStart(), estimateTokens(prompt, content));
                    }
                    // 先落库再通知订阅者完成并移除广播流，确保后续到达者必定能无缝命中共享缓存
                    closePublicStream.accept(true, null);
                    finish(emitter);
                } else {
                    refundQuota(userId, ticket, refunded);
                    closePublicStream.accept(false, new IllegalStateException("AI 返回为空"));
                    streamText(fallback, emitter);
                }
            } finally {
                releaseLock.run();
            }
        };

        final Disposable subscription;
        try {
            subscription = aiChatClient
                    .webClient(properties.getBaseUrl(), properties.getApiKey())
                    .post()
                    .uri(java.net.URI.create(aiChatClient.completionsUrl(properties.getBaseUrl())))
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {
                    })
                    .timeout(Duration.ofSeconds(properties.getTimeoutSeconds()))
                    .subscribe(event -> {
                        String data = event.data();
                        if (data == null || data.isBlank()) {
                            return;
                        }
                        if (DONE.equals(data.trim())) {
                            // 有的 OpenAI 兼容实现发完 [DONE] 不立刻断连接，主动收尾
                            if (finished.compareAndSet(false, true)) {
                                completeSuccessOrEmpty.run();
                            }
                            return;
                        }
                        String delta = extractDelta(data);
                        if (delta == null || delta.isEmpty()) {
                            return;
                        }
                        answer.append(delta);
                        if (publicSink != null && !publicStreamClosed.get()) {
                            synchronized (publicSink) {
                                publicSink.tryEmitNext(delta);
                            }
                        }
                        send(emitter, delta);
                    }, error -> {
                        if (!finished.compareAndSet(false, true)) {
                            return;
                        }
                        log.warn("LLM 流式调用失败：{}", error.getMessage());
                        try {
                            if (answer.length() == 0) {
                                refundQuota(userId, ticket, refunded);
                                closePublicStream.accept(false, error);
                                streamText(fallback, emitter);
                            } else {
                                // 已输出部分内容：上游 token 已计费，补记消耗但不污染缓存，末尾附参考解析兜底
                                if (ticket.pool() != AiQuotaService.Pool.GLOBAL_ONLY) {
                                    quotaService.addTokens(userId, ticket.weekStart(),
                                            estimateTokens(prompt, answer.toString()));
                                }
                                String suffix = "\n\n（AI 中断，先看参考解析）\n" + fallback;
                                if (publicSink != null && !publicStreamClosed.get()) {
                                    synchronized (publicSink) {
                                        publicSink.tryEmitNext(suffix);
                                    }
                                }
                                closePublicStream.accept(true, null);
                                send(emitter, suffix);
                                finish(emitter);
                            }
                        } finally {
                            releaseLock.run();
                        }
                    }, () -> {
                        if (!finished.compareAndSet(false, true)) {
                            return;
                        }
                        completeSuccessOrEmpty.run();
                    });
        } catch (RuntimeException e) {
            closePublicStream.accept(false, e);
            throw e;
        }

        // SseEmitter.onCompletion/onTimeout 为覆盖式回调，必须把取消订阅、关闭广播流与释放锁/号牌合并在同一个幂等清理中
        Runnable cleanup = () -> {
            subscription.dispose();
            closePublicStream.accept(false, new IllegalStateException("主生成连接已断开"));
            releaseLock.run();
        };
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> {
            cleanup.run();
            emitter.complete();
        });
        emitter.onError(error -> {
            cleanup.run();
            emitter.complete();
        });
    }

    private String extractDelta(String data) {
        try {
            JsonNode root = objectMapper.readTree(data);
            JsonNode content = root.path("choices").path(0).path("delta").path("content");
            return content.isMissingNode() || content.isNull() ? null : content.asText();
        } catch (Exception e) {
            return null;
        }
    }

    private String buildPrompt(PracticeRecord record, Question question) {
        return buildPrompt(question, record.getSubmittedAnswer());
    }

    /**
     * submittedAnswer 为 null 表示公共题共享讲解：内容不掺入某个用户的答案，
     * 否则一份缓存只对答出那个错误答案的人有效，等于没缓存。
     */
    private String buildPrompt(Question question, String submittedAnswer) {
        StringBuilder kpNames = new StringBuilder();
        List<Long> kpIds = questionMapper.selectKpIds(question.getId());
        if (!kpIds.isEmpty()) {
            for (KnowledgePoint kp : knowledgePointMapper.selectByIds(kpIds)) {
                if (kpNames.length() > 0) {
                    kpNames.append("、");
                }
                kpNames.append(kp.getName());
            }
        }
        String prompt = "你是考研数学辅导老师。请针对下面这道题，用高中生能懂的话讲三点：\n"
                + "1. 用户可能为什么错；2. 正确思路；3. 易错点。\n"
                + "不要编造教材原文，不确定就明确说不确定。\n\n"
                + "题目：" + question.getContent() + "\n"
                + "选项：" + (question.getOptions() == null ? "无" : question.getOptions()) + "\n"
                + "用户答案：" + (submittedAnswer == null ? "未记录" : submittedAnswer) + "\n"
                + "正确答案：" + question.getAnswer() + "\n"
                + "参考解析：" + (question.getAnalysis() == null ? "无" : question.getAnalysis()) + "\n"
                + "知识点：" + (kpNames.length() == 0 ? "未标注" : kpNames) + "\n";
        int max = Math.max(500, properties.getMaxContextChars());
        return prompt.length() <= max ? prompt : prompt.substring(0, max);
    }

    private String buildFallback(Question question) {
        String analysis = StringUtils.hasText(question.getAnalysis())
                ? question.getAnalysis() : "这道题暂时没有解析。";
        return "AI 讲解暂时不可用，先看参考解析：\n" + analysis
                + "\n\n正确答案：" + question.getAnswer();
    }

    private void save(PracticeRecord record, Question question, String answerHash,
                      String content, String model, boolean sharePublicCache) {
        try {
            AiExplanation explanation = new AiExplanation();
            explanation.setUserId(record.getUserId());
            explanation.setQuestionId(question.getId());
            explanation.setAnswerHash(answerHash);
            explanation.setPracticeRecordId(record.getId());
            explanation.setContent(content);
            explanation.setModel(model);
            aiExplanationMapper.upsert(explanation);
        } catch (Exception e) {
            log.warn("AI 讲解落库失败：{}", e.getMessage());
        }
        if (!sharePublicCache) {
            return;
        }
        // 首次真实生成后回写共享缓存：之后所有人（包括没扣过配额的人）都免费命中
        try {
            aiExplanationMapper.upsertPublic(question.getId(), PUBLIC_ANSWER_HASH, content, model);
        } catch (Exception e) {
            log.warn("公共题讲解写入共享缓存失败：{}", e.getMessage());
        }
    }

    private void refundQuota(Long userId, AiQuotaService.QuotaTicket ticket,
                             AtomicBoolean refunded) {
        if (refunded.compareAndSet(false, true)) {
            quotaService.refund(userId, ticket);
        }
    }

    private int estimateTokens(String prompt, String answer) {
        return Math.max(1, (prompt.length() + answer.length()) / 4);
    }

    /**
     * 订阅同一道公共题的在途广播流（Singleflight Follower）：
     * 晚到达的用户通过 replay().all() 自动补齐已吐出的历史分片，再同步接收实时输出；
     * 自身断连只取消自己的订阅，不影响主生成流与其他订阅者。
     */
    private void attachToPublicStream(Sinks.Many<String> sink, Question question, SseEmitter emitter) {
        AtomicBoolean receivedAny = new AtomicBoolean(false);
        AtomicBoolean done = new AtomicBoolean(false);
        Disposable subscription = sink.asFlux().subscribe(
                chunk -> {
                    receivedAny.set(true);
                    send(emitter, chunk);
                },
                error -> {
                    if (!done.compareAndSet(false, true)) {
                        return;
                    }
                    if (!receivedAny.get()) {
                        String shared = aiExplanationMapper.selectPublicContent(
                                question.getId(), PUBLIC_ANSWER_HASH);
                        if (StringUtils.hasText(shared)) {
                            streamText(shared, emitter);
                            return;
                        }
                        streamText(buildFallback(question), emitter);
                    } else {
                        send(emitter, "\n\n（AI 中断，先看参考解析）\n" + buildFallback(question));
                        finish(emitter);
                    }
                },
                () -> {
                    if (!done.compareAndSet(false, true)) {
                        return;
                    }
                    finish(emitter);
                });
        Runnable cleanup = subscription::dispose;
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> {
            cleanup.run();
            emitter.complete();
        });
        emitter.onError(error -> {
            cleanup.run();
            emitter.complete();
        });
    }

    private void streamText(String text, SseEmitter emitter) {
        int chunkSize = 40;
        for (int i = 0; i < text.length(); i += chunkSize) {
            if (!send(emitter, text.substring(i, Math.min(text.length(), i + chunkSize)))) {
                return;
            }
        }
        finish(emitter);
    }

    private boolean send(SseEmitter emitter, String text) {
        try {
            emitter.send(SseEmitter.event().data(text));
            return true;
        } catch (IOException | IllegalStateException e) {
            emitter.complete();
            return false;
        }
    }

    private void finish(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().name("done").data(DONE));
            emitter.complete();
        } catch (IOException | IllegalStateException e) {
            emitter.complete();
        }
    }

    private void sendError(SseEmitter emitter, String message) {
        try {
            emitter.send(SseEmitter.event().name("error").data(message));
        } catch (IOException | IllegalStateException ignored) {
            // 客户端可能已断开
        } finally {
            emitter.complete();
        }
    }

    /**
     * 管理端预热：给「公共题中还没有共享讲解」的题批量生成。
     *
     * <p>顺序执行 + 每题 200ms，是刻意不用线程池：预热是低频运维动作，
     * 并发只会把上游限流和账单打爆；单题失败只计数，不影响后续题目。
     */
    public PublicExplanationWarmupVO warmup(int limit) {
        int safeLimit = Math.min(WARMUP_MAX_LIMIT, Math.max(1, limit));
        List<Question> questions = questionMapper.selectPublicWithoutExplanation(safeLimit);
        // 开关关闭或没配模型时不生成，直接告诉调用方整批跳过，便于运维判断
        if (!properties.getPublicCache().isEnabled() || !properties.isEnabled()
                || !StringUtils.hasText(properties.getBaseUrl())
                || !StringUtils.hasText(properties.getApiKey())) {
            return new PublicExplanationWarmupVO(0, questions.size(), 0);
        }
        int generated = 0;
        int failed = 0;
        for (int i = 0; i < questions.size(); i++) {
            Question question = questions.get(i);
            try {
                String content = requestExplanation(question);
                if (StringUtils.hasText(content)) {
                    aiExplanationMapper.upsertPublic(question.getId(), PUBLIC_ANSWER_HASH,
                            content, properties.getModel());
                    generated++;
                } else {
                    failed++;
                }
            } catch (Exception e) {
                failed++;
                log.warn("公共题讲解预热失败 questionId={}: {}", question.getId(), e.getMessage());
            }
            // 最后一题后面不用再等
            if (i < questions.size() - 1 && !sleepBetweenWarmup()) {
                break;
            }
        }
        return new PublicExplanationWarmupVO(generated, 0, failed);
    }

    /** 预热是同步阻塞调用：题库共享讲解不涉及用户答案，因此提示词不带 submittedAnswer */
    private String requestExplanation(Question question) {
        Map<String, Object> body = new HashMap<>();
        body.put("model", properties.getModel());
        body.put("stream", false);
        body.put("temperature", 0.3);
        body.put("messages", List.of(Map.of("role", "user",
                "content", buildPrompt(question, null))));
        JsonNode response = aiChatClient.postJson(properties.getBaseUrl(), properties.getApiKey(),
                body, Duration.ofSeconds(properties.getTimeoutSeconds()));
        if (response == null) {
            return null;
        }
        return response.path("choices").path(0).path("message").path("content").asText("").trim();
    }

    private boolean sleepBetweenWarmup() {
        try {
            Thread.sleep(WARMUP_SLEEP_MILLIS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** 包可见：供单测断言活跃流号牌是否正确归还、无泄漏无多还 */
    int availableLlmStreamPermits() {
        return llmStreamPermits.availablePermits();
    }

    /** 包可见：供单测断言公共题广播流收尾后无残留、不泄漏内存 */
    int activePublicStreamCount() {
        return publicStreams.size();
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
