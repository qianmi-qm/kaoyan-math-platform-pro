package com.kaoyan.platform.ai.embedding;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.kaoyan.platform.ai.config.AiProperties;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("单题向量增量索引")
class EmbeddingIndexServiceTest {

    @Mock
    private QuestionEmbeddingRepository repository;
    @Mock
    private AiEmbeddingClient embeddingClient;
    @Mock
    private VectorIndexService index;
    @Mock
    private QuestionMapper questionMapper;

    private EmbeddingIndexService service;

    @BeforeEach
    void setUp() {
        AiProperties properties = new AiProperties();
        properties.getEmbedding().setEnabled(true);
        properties.getEmbedding().setModel("embedding-3");
        properties.getEmbedding().setDim(1024);
        service = new EmbeddingIndexService(repository, embeddingClient, index,
                properties, questionMapper);
    }

    private Question question(Long id, Long ownerId) {
        Question question = new Question();
        question.setId(id);
        question.setContent("求极限");
        question.setOwnerId(ownerId);
        return question;
    }

    @Test
    @DisplayName("公共题：向量化后落库并更新内存索引")
    void indexesPublicQuestion() {
        when(questionMapper.selectById(10L)).thenReturn(question(10L, null));
        float[] vector = new float[1024];
        vector[0] = 1f;
        when(embeddingClient.embedOne(anyString())).thenReturn(vector);

        service.indexOne(10L);

        verify(repository).upsert(eq(10L), eq("embedding-3"), eq(1024),
                any(float[].class), anyString());
        verify(index).put(10L, vector);
    }

    @Test
    @DisplayName("用户私有题：从共享索引移除，不调 embedding")
    void removesPrivateQuestion() {
        when(questionMapper.selectById(11L)).thenReturn(question(11L, 7L));

        service.indexOne(11L);

        verify(repository).deleteByQuestion(11L, "embedding-3");
        verify(index).remove(11L);
        verify(embeddingClient, never()).embedOne(anyString());
    }

    @Test
    @DisplayName("题目已删除：摘掉索引，不抛异常")
    void removesMissingQuestion() {
        when(questionMapper.selectById(12L)).thenReturn(null);

        service.indexOne(12L);

        verify(repository).deleteByQuestion(12L, "embedding-3");
        verify(index).remove(12L);
    }

    @Test
    @DisplayName("向量服务异常：只记日志，不向上抛")
    void swallowsEmbeddingFailure() {
        when(questionMapper.selectById(13L)).thenReturn(question(13L, null));
        when(embeddingClient.embedOne(anyString())).thenThrow(new RuntimeException("network"));

        assertDoesNotThrow(() -> service.indexOne(13L));
        verify(repository, never()).upsert(any(), anyString(), anyInt(), any(), anyString());
    }
}
