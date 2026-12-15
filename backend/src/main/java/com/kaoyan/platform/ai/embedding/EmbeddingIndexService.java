package com.kaoyan.platform.ai.embedding;

import com.kaoyan.platform.ai.config.AiProperties;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 向量索引重建。
 *
 * <p>只索引公共题（question.owner_id IS NULL）：用户自建题是私有数据，
 * 混进共享索引会让 A 的题出现在 B 的相似题里，属于越权。
 *
 * <p>content_hash 未变就跳过：embedding 接口按 token 计费，全量重算既慢又浪费；
 * 只有题目内容真改过才重新调接口。
 *
 * <p>先写库、最后一次性 reload：重建期间读请求看到的始终是旧索引，
 * 不会出现"一半旧向量一半新向量"的中间态。
 *
 * <p>用 AtomicBoolean 而非分布式锁：这是低频运维动作，多实例同时触发
 * 最多是重复劳动，不会写坏数据。
 */
@Service
public class EmbeddingIndexService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingIndexService.class);
    private static final int PAGE_SIZE = 100;

    private final QuestionEmbeddingRepository repository;
    private final AiEmbeddingClient embeddingClient;
    private final VectorIndexService index;
    private final AiProperties properties;
    private final QuestionMapper questionMapper;
    private final AtomicBoolean rebuilding = new AtomicBoolean(false);
    /**
     * 单线程：题目写入是低频动作，一个线程足够；
     * 单线程还能天然避免同一道题被并发重算导致后写覆盖前写。
     */
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "embedding-index");
        thread.setDaemon(true);
        return thread;
    });

    public EmbeddingIndexService(QuestionEmbeddingRepository repository,
                                 AiEmbeddingClient embeddingClient,
                                 VectorIndexService index,
                                 AiProperties properties,
                                 QuestionMapper questionMapper) {
        this.repository = repository;
        this.embeddingClient = embeddingClient;
        this.index = index;
        this.properties = properties;
        this.questionMapper = questionMapper;
    }

    /**
     * 题目新增/修改后的异步增量索引。
     *
     * <p>异步的原因：embedding 是一次外部 HTTP 调用（约 100-300ms），
     * 放在管理员保存题目的同步路径里会拖慢接口、还可能因为超时把已提交的事务拖成超时。
     * 失败只记 warn：索引是增强能力，下次启动 reload 或手动 rebuild 都能补上。
     */
    public void indexAsync(Long questionId) {
        if (questionId == null) {
            return;
        }
        AiProperties.Embedding cfg = properties.getEmbedding();
        if (!cfg.isEnabled() || !embeddingClient.configured()) {
            return;
        }
        worker.submit(() -> indexOne(questionId));
    }

    /** 同步索引单题，包可见便于测试 */
    void indexOne(Long questionId) {
        AiProperties.Embedding cfg = properties.getEmbedding();
        try {
            Question question = questionMapper.selectById(questionId);
            if (question == null || question.getOwnerId() != null) {
                // 题目被删或转成用户私有题：从共享索引里摘掉，避免越权出现在别人的相似题里
                repository.deleteByQuestion(questionId, cfg.getModel());
                index.remove(questionId);
                return;
            }
            String text = EmbeddingTextBuilder.build(question.getContent(), question.getOptions());
            float[] vector = embeddingClient.embedOne(text);
            repository.upsert(questionId, cfg.getModel(), cfg.getDim(), vector,
                    hash(question.getContent(), question.getOptions()));
            index.put(questionId, vector);
        } catch (Exception e) {
            log.warn("单题向量增量索引失败 questionId={}：{}", questionId, e.getMessage());
        }
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    public RebuildResult rebuild() {
        AiProperties.Embedding cfg = properties.getEmbedding();
        if (!cfg.isEnabled()) {
            return failed("向量功能未启用");
        }
        if (!embeddingClient.configured()) {
            return failed("缺少 embedding API Key");
        }
        if (!rebuilding.compareAndSet(false, true)) {
            return failed("已有重建任务在执行");
        }
        int embedded = 0;
        int skipped = 0;
        int failed = 0;
        try {
            int offset = 0;
            while (true) {
                List<QuestionEmbeddingRepository.PublicQuestionRow> rows =
                        repository.selectPublicQuestions(offset, PAGE_SIZE);
                if (rows.isEmpty()) {
                    break;
                }
                List<QuestionEmbeddingRepository.PublicQuestionRow> todo = new ArrayList<>();
                for (QuestionEmbeddingRepository.PublicQuestionRow row : rows) {
                    if (isUnchanged(row, cfg.getModel())) {
                        skipped++;
                    } else {
                        todo.add(row);
                    }
                }
                int success = embedAndStore(todo, cfg);
                embedded += success;
                failed += todo.size() - success;
                offset += PAGE_SIZE;
            }
            int size = index.reload();
            // 全部失败时不能报 success：否则运维看到"成功"却索引为 0，会误以为已经建好
            boolean ok = failed == 0 || embedded > 0;
            log.info("向量重建完成：写入 {}，跳过 {}，失败 {}，索引 {} 条",
                    embedded, skipped, failed, size);
            return new RebuildResult(embedded, skipped, failed, ok,
                    ok ? "索引条数 " + size : "全部失败，请检查 embedding key 与额度");
        } finally {
            rebuilding.set(false);
        }
    }

    private boolean isUnchanged(QuestionEmbeddingRepository.PublicQuestionRow row, String model) {
        QuestionEmbeddingRepository.EmbeddingRow existing = repository.selectOne(row.id(), model);
        return existing != null && hash(row).equals(existing.contentHash());
    }

    /** 返回成功写入条数；单批失败只记 warn，不让脏数据阻断整次重建 */
    private int embedAndStore(List<QuestionEmbeddingRepository.PublicQuestionRow> rows,
                              AiProperties.Embedding cfg) {
        if (rows.isEmpty()) {
            return 0;
        }
        int success = 0;
        int batch = Math.max(1, Math.min(16, cfg.getBatchSize()));
        for (int start = 0; start < rows.size(); start += batch) {
            List<QuestionEmbeddingRepository.PublicQuestionRow> slice =
                    rows.subList(start, Math.min(rows.size(), start + batch));
            List<String> texts = slice.stream()
                    .map(row -> EmbeddingTextBuilder.build(row.content(), row.options()))
                    .toList();
            try {
                List<float[]> vectors = embeddingClient.embedBatch(texts);
                for (int i = 0; i < slice.size(); i++) {
                    QuestionEmbeddingRepository.PublicQuestionRow row = slice.get(i);
                    repository.upsert(row.id(), cfg.getModel(), cfg.getDim(), vectors.get(i),
                            hash(row));
                    success++;
                }
            } catch (Exception e) {
                log.warn("批量向量化失败，跳过 {} 条：{}", slice.size(), e.getMessage());
            }
        }
        return success;
    }

    private String hash(QuestionEmbeddingRepository.PublicQuestionRow row) {
        return hash(row.content(), row.options());
    }

    private String hash(String content, String options) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(((content == null ? "" : content) + "\n"
                    + (options == null ? "" : options))
                    .getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            // SHA-256 一定存在，走不到这里；退化成唯一值，保证不会被误判成"内容没变"
            return String.valueOf(System.nanoTime());
        }
    }

    private RebuildResult failed(String message) {
        return new RebuildResult(0, 0, 0, false, message);
    }

    /**
     * @param embedded 新增或更新的条数
     * @param skipped  内容未变、跳过的条数
     * @param failed   失败条数
     * @param success  是否执行完成
     * @param message  结果说明
     */
    public record RebuildResult(int embedded, int skipped, int failed, boolean success,
                                String message) {
    }
}
