package com.kaoyan.platform.ai.embedding;

import com.kaoyan.platform.ai.config.AiProperties;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

/**
 * 进程内向量索引：启动时全量载入，题目增改时增量更新。
 *
 * <p>用 ConcurrentHashMap 而不是数组 + 下标表：题库是千级，
 * 哈希表的常数开销可以忽略，换来的是增量更新（单题 put）不需要重建整个数组。
 *
 * <p>为什么不用 @PostConstruct：建表迁移是 ApplicationRunner 阶段执行的，
 * @PostConstruct 更早，首次启动会查一张还不存在的表。放在 @Order(6) 的
 * ApplicationRunner 里，保证迁移（@Order(5)）先跑完。
 *
 * <p>加载失败不阻断启动：向量是增强能力，失败时 ready() 返回 false，
 * 调用方回退到原有随机取题逻辑。
 */
@Service
@Order(6)
public class VectorIndexService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(VectorIndexService.class);

    private final QuestionEmbeddingRepository repository;
    private final AiProperties properties;

    /** 题目 id → 已 L2 归一化的向量；整体替换而不是原地清空，避免并发读到半空索引 */
    private volatile Map<Long, float[]> index = Map.of();

    public VectorIndexService(QuestionEmbeddingRepository repository, AiProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        reload();
    }

    /** 全量重载；返回索引条数，0 表示未启用或没有数据 */
    public synchronized int reload() {
        AiProperties.Embedding cfg = properties.getEmbedding();
        if (!cfg.isEnabled()) {
            index = Map.of();
            return 0;
        }
        try {
            Map<Long, float[]> next = new ConcurrentHashMap<>();
            int mismatched = 0;
            for (QuestionEmbeddingRepository.EmbeddingRow row : repository.selectAll(cfg.getModel())) {
                if (row.vector().length == cfg.getDim()) {
                    next.put(row.questionId(), row.vector());
                } else {
                    // 维度不符通常是换了 embedding 模型却没重建索引：跳过并告警，
                    // 否则点积会按较短的长度截断，算出看起来正常但完全错误的相似度
                    mismatched++;
                }
            }
            if (mismatched > 0) {
                log.warn("向量索引有 {} 条维度不符（期望 {}），已跳过；请执行 rebuild",
                        mismatched, cfg.getDim());
            }
            index = next;
            log.info("向量索引已加载：{} 条，model={}，dim={}",
                    next.size(), cfg.getModel(), cfg.getDim());
            return next.size();
        } catch (Exception e) {
            // 表还没建好、数据库不可用等都走这里：保持空索引，主链路降级
            log.warn("向量索引加载失败，相似题回退原逻辑：{}", e.getMessage());
            index = Map.of();
            return 0;
        }
    }

    /** 只读快照，调用方直接遍历，不需要加锁 */
    public Map<Long, float[]> snapshot() {
        return index;
    }

    /** 单题增量：题目新增/修改后由重建服务调用，只改内存，落库由调用方负责 */
    public synchronized void put(Long questionId, float[] vector) {
        if (vector == null || vector.length == 0) {
            return;
        }
        Map<Long, float[]> next = new ConcurrentHashMap<>(index);
        next.put(questionId, vector);
        index = next;
    }

    /** 单题移除：题目删除或转成用户私有题时调用 */
    public synchronized void remove(Long questionId) {
        if (!index.containsKey(questionId)) {
            return;
        }
        Map<Long, float[]> next = new ConcurrentHashMap<>(index);
        next.remove(questionId);
        index = next;
    }

    public boolean ready() {
        return properties.getEmbedding().isEnabled() && !index.isEmpty();
    }

    public int size() {
        return index.size();
    }
}
