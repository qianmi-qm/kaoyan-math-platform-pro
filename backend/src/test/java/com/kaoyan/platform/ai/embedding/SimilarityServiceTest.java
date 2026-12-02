package com.kaoyan.platform.ai.embedding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.kaoyan.platform.ai.config.AiProperties;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.KnowledgePointMapper;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("相似题召回打分")
class SimilarityServiceTest {

    @Mock
    private VectorIndexService index;
    @Mock
    private AiEmbeddingClient embeddingClient;
    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private KnowledgePointMapper knowledgePointMapper;

    private SimilarityService service;

    @BeforeEach
    void setUp() {
        AiProperties properties = new AiProperties();
        properties.getEmbedding().setEnabled(true);
        properties.getEmbedding().setMinScore(0.5);
        service = new SimilarityService(index, embeddingClient, questionMapper,
                knowledgePointMapper, properties);
    }

    private Question question(Long id) {
        Question question = new Question();
        question.setId(id);
        question.setContent("题目" + id);
        return question;
    }

    @Test
    @DisplayName("按余弦降序返回，低于阈值的题被过滤")
    void ranksByCosineAndFiltersLowScore() {
        when(index.ready()).thenReturn(true);
        when(embeddingClient.configured()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenReturn(new float[]{1f, 0f});
        when(index.snapshot()).thenReturn(Map.of(
                1L, new float[]{1f, 0f},
                2L, new float[]{0.6f, 0.8f},
                3L, new float[]{0f, 1f}));
        when(questionMapper.selectByIds(anyList())).thenReturn(List.of(question(1L), question(2L)));

        List<SimilarityHit> hits = service.recallByText("求极限", 5);

        // 纯文本召回无知识点可对齐，直接按纯余弦计分：1.0、0.6 通过，0 被 min-score 过滤
        assertEquals(2, hits.size());
        assertEquals(1L, hits.get(0).questionId());
        assertEquals(2L, hits.get(1).questionId());
        assertEquals(1.0, hits.get(0).score());
        assertEquals(0.6, hits.get(1).score());
        assertTrue(hits.get(0).score() > hits.get(1).score());
    }

    @Test
    @DisplayName("索引未就绪：直接返回空，不调用 embedding 接口")
    void emptyIndexReturnsEmpty() {
        when(index.ready()).thenReturn(false);

        assertTrue(service.recallByText("求极限", 5).isEmpty());
    }

    @Test
    @DisplayName("向量服务报错：降级为空结果，不向调用方抛异常")
    void embeddingFailureDegradesQuietly() {
        when(index.ready()).thenReturn(true);
        when(embeddingClient.configured()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenThrow(new RuntimeException("network"));

        assertTrue(service.recallByText("求极限", 5).isEmpty());
    }

    @Test
    @DisplayName("查重：分数低于 min-score 不算命中")
    void findDuplicateRespectsMinScore() {
        when(index.ready()).thenReturn(true);
        when(embeddingClient.configured()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenReturn(new float[]{1f, 0f});
        when(index.snapshot()).thenReturn(Map.of(9L, new float[]{0f, 1f}));

        assertTrue(service.findDuplicate("某道题").isEmpty());
    }

    @Test
    @DisplayName("查重：无知识点时不乘 0.85 压低分数，余弦 0.80 正常命中 0.75 阈值")
    void findDuplicateUsesPureCosineWithoutKpPenalty() {
        when(index.ready()).thenReturn(true);
        when(embeddingClient.configured()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenReturn(new float[]{1f, 0f});
        when(index.snapshot()).thenReturn(Map.of(9L, new float[]{0.8f, 0.6f}));
        when(questionMapper.selectByIds(anyList())).thenReturn(List.of(question(9L)));

        var hit = service.findDuplicate("某道题");
        assertTrue(hit.isPresent());
        assertEquals(9L, hit.get().questionId());
        assertEquals(0.8, hit.get().score());
    }
}
