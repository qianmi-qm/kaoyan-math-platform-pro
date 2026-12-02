package com.kaoyan.platform.ai.embedding;

import com.kaoyan.platform.ai.config.AiProperties;
import com.kaoyan.platform.question.entity.KnowledgePoint;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.KnowledgePointMapper;
import com.kaoyan.platform.question.mapper.QuestionKpRow;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 语义相似题召回。
 *
 * <p>打分用 0.85 * 余弦 + 0.15 * 知识点重合：
 * 纯向量对公式题不稳（符号多、语义短），纯知识点又退化成原来的随机取题；
 * 加权让"同一知识点且表述接近"的题排在最前，知识点权重只做微调。
 *
 * <p>候选集是全量索引（千级）：1024 维点积 1000 次不到 1ms，
 * 为省这点时间去做倒排/分桶，反而引入维护成本。
 *
 * <p>不做结果缓存：题目内容一改缓存就脏，而单次召回 < 10ms，
 * 缓存的失效复杂度比收益高。
 */
@Service
public class SimilarityService {

    private static final Logger log = LoggerFactory.getLogger(SimilarityService.class);
    private static final int MAX_LIMIT = 8;
    private static final int BRIEF_CHARS = 80;
    private static final double VECTOR_WEIGHT = 0.85;
    private static final double KP_WEIGHT = 0.15;

    private final VectorIndexService index;
    private final AiEmbeddingClient embeddingClient;
    private final QuestionMapper questionMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final AiProperties properties;

    public SimilarityService(VectorIndexService index, AiEmbeddingClient embeddingClient,
                             QuestionMapper questionMapper,
                             KnowledgePointMapper knowledgePointMapper,
                             AiProperties properties) {
        this.index = index;
        this.embeddingClient = embeddingClient;
        this.questionMapper = questionMapper;
        this.knowledgePointMapper = knowledgePointMapper;
        this.properties = properties;
    }

    /** 按文本召回（拍照搜题、题目题干都能用） */
    public List<SimilarityHit> recallByText(String text, int topK) {
        if (!index.ready() || !embeddingClient.configured() || !StringUtils.hasText(text)) {
            return List.of();
        }
        float[] query;
        try {
            query = embeddingClient.embedOne(EmbeddingTextBuilder.normalize(text));
        } catch (Exception e) {
            // 向量服务故障必须降级，不能把相似题变成必然失败
            log.warn("相似题查询向量化失败，返回空结果：{}", e.getMessage());
            return List.of();
        }
        return rank(query, List.of(), topK, null);
    }

    /** 按题目 id 召回：索引里有就直接用，没有就现算一次（不落库，避免读路径写数据） */
    public List<SimilarityHit> recallByQuestionId(Long questionId, int topK) {
        if (!index.ready() || questionId == null) {
            return List.of();
        }
        List<Long> kpIds = questionMapper.selectKpIds(questionId);
        float[] query = index.snapshot().get(questionId);
        if (query == null) {
            if (!embeddingClient.configured()) {
                return List.of();
            }
            Question question = questionMapper.selectById(questionId);
            if (question == null) {
                return List.of();
            }
            try {
                query = embeddingClient.embedOne(
                        EmbeddingTextBuilder.build(question.getContent(), question.getOptions()));
            } catch (Exception e) {
                log.warn("题目 {} 向量化失败，返回空结果：{}", questionId, e.getMessage());
                return List.of();
            }
        }
        return rank(query, kpIds, topK, questionId);
    }

    /**
     * 拍照查重：只关心"是不是同一道题"，取 top1 并卡 duplicate-min-score。
     * 这个阈值比相似题推荐高：误报"题库里有"会让用户怀疑识别结果，代价比漏报大。
     */
    public Optional<SimilarityHit> findDuplicate(String text) {
        return recallByText(text, 1).stream()
                .filter(hit -> hit.score() >= properties.getEmbedding().getDuplicateMinScore())
                .findFirst();
    }

    private List<SimilarityHit> rank(float[] query, List<Long> queryKpIds, int topK,
                                     Long excludeId) {
        int limit = Math.min(MAX_LIMIT, Math.max(1, topK));
        Map<Long, float[]> snapshot = index.snapshot();
        if (snapshot.isEmpty()) {
            return List.of();
        }
        List<Long> candidates = new ArrayList<>(snapshot.size());
        for (Long id : snapshot.keySet()) {
            if (excludeId == null || !excludeId.equals(id)) {
                candidates.add(id);
            }
        }
        if (candidates.isEmpty()) {
            return List.of();
        }

        // 拍照查重没有 query 题，也就没有知识点可对齐：
        // 跳过千级候选的 kp 批量查询，只算余弦，省一次大 IN
        Map<Long, Set<Long>> kpByQuestion = queryKpIds.isEmpty()
                ? Map.of()
                : loadKpMap(candidates);
        Set<Long> queryKpSet = new HashSet<>(queryKpIds);
        double minScore = properties.getEmbedding().getMinScore();

        List<SimilarityHit> scored = new ArrayList<>();
        for (Long id : candidates) {
            float[] vector = snapshot.get(id);
            if (vector == null || vector.length != query.length) {
                continue;
            }
            double cosine = dot(query, vector);
            double score;
            if (queryKpSet.isEmpty()) {
                // 无知识点可对齐（如拍照查重、纯文本召回）：直接按纯余弦计分，避免最高分被压到 0.85
                score = cosine;
            } else {
                double overlap = overlapRatio(queryKpSet, kpByQuestion.getOrDefault(id, Set.of()));
                score = VECTOR_WEIGHT * cosine + KP_WEIGHT * overlap;
            }
            if (score < minScore) {
                continue;
            }
            scored.add(new SimilarityHit(id, round(score), "", List.of()));
        }
        scored.sort(Comparator.comparingDouble(SimilarityHit::score).reversed());
        List<SimilarityHit> top = scored.size() > limit ? scored.subList(0, limit) : scored;
        return fillDetails(top, kpByQuestion);
    }

    /** 批量回填题干摘要与知识点名称：一次查题、一次查知识点，避免 N+1 */
    private List<SimilarityHit> fillDetails(List<SimilarityHit> hits,
                                            Map<Long, Set<Long>> kpByQuestion) {
        if (hits.isEmpty()) {
            return hits;
        }
        List<Long> ids = hits.stream().map(SimilarityHit::questionId).toList();
        Map<Long, Question> questionById = new HashMap<>();
        for (Question question : questionMapper.selectByIds(ids)) {
            questionById.put(question.getId(), question);
        }
        // 只取命中题目的知识点：kpByQuestion 覆盖全部候选（千级），
        // 全量塞进 IN 会让 SQL 参数列表膨胀几百倍，且大部分用不上
        Set<Long> allKpIds = new HashSet<>();
        for (SimilarityHit hit : hits) {
            allKpIds.addAll(kpByQuestion.getOrDefault(hit.questionId(), Set.of()));
        }
        Map<Long, String> kpNameById = new HashMap<>();
        if (!allKpIds.isEmpty()) {
            for (KnowledgePoint kp : knowledgePointMapper.selectByIds(new ArrayList<>(allKpIds))) {
                kpNameById.put(kp.getId(), kp.getName());
            }
        }
        List<SimilarityHit> result = new ArrayList<>(hits.size());
        for (SimilarityHit hit : hits) {
            Question question = questionById.get(hit.questionId());
            if (question == null) {
                continue;
            }
            List<String> names = kpByQuestion.getOrDefault(hit.questionId(), Set.of()).stream()
                    .map(kpNameById::get)
                    .filter(StringUtils::hasText)
                    .toList();
            result.add(new SimilarityHit(hit.questionId(), hit.score(),
                    brief(question.getContent()), names));
        }
        return result;
    }

    private Map<Long, Set<Long>> loadKpMap(List<Long> questionIds) {
        Map<Long, Set<Long>> map = new HashMap<>();
        int chunk = 500;
        for (int start = 0; start < questionIds.size(); start += chunk) {
            List<Long> slice = questionIds.subList(start, Math.min(questionIds.size(), start + chunk));
            for (QuestionKpRow row : questionMapper.selectKpRowsByQuestionIds(slice)) {
                map.computeIfAbsent(row.getQuestionId(), key -> new HashSet<>()).add(row.getKpId());
            }
        }
        return map;
    }

    /** 已归一化向量的余弦 = 点积 */
    static double dot(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += (double) a[i] * b[i];
        }
        return sum;
    }

    static double overlapRatio(Set<Long> query, Set<Long> candidate) {
        if (query.isEmpty() || candidate.isEmpty()) {
            return 0;
        }
        int hit = 0;
        for (Long id : query) {
            if (candidate.contains(id)) {
                hit++;
            }
        }
        return (double) hit / query.size();
    }

    private static double round(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    private static String brief(String content) {
        if (content == null) {
            return "";
        }
        String trimmed = content.strip();
        return trimmed.length() <= BRIEF_CHARS ? trimmed : trimmed.substring(0, BRIEF_CHARS) + "…";
    }
}
