package com.kaoyan.platform.question.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaoyan.platform.ai.embedding.EmbeddingIndexService;
import com.kaoyan.platform.ai.mapper.AiExplanationMapper;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import com.kaoyan.platform.question.dto.QuestionCreateDTO;
import com.kaoyan.platform.question.dto.QuestionQueryDTO;
import com.kaoyan.platform.question.entity.KnowledgePoint;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.KnowledgePointMapper;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import com.kaoyan.platform.question.vo.QuestionVO;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

/**
 * 题库业务层测试：只验证校验规则与组装逻辑，不连库。
 *
 * 覆盖的是"改代码最容易改坏"的几处：题干去重、知识点存在性、
 * 选项 JSON 校验、分页时空结果不产生额外查询、相似题数量上限。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("题库业务")
class QuestionServiceImplTest {

    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private KnowledgePointMapper knowledgePointMapper;
    @Mock
    private EmbeddingIndexService embeddingIndexService;
    @Mock
    private AiExplanationMapper aiExplanationMapper;

    private QuestionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new QuestionServiceImpl(questionMapper, knowledgePointMapper,
                new ObjectMapper(), embeddingIndexService, aiExplanationMapper);
    }

    private QuestionCreateDTO dto(String content, String options, List<Long> kpIds) {
        QuestionCreateDTO dto = new QuestionCreateDTO();
        dto.setType(1);
        dto.setContent(content);
        dto.setOptions(options);
        dto.setAnswer("A");
        dto.setAnalysis("解析");
        dto.setDifficulty(2);
        dto.setKpIds(kpIds);
        return dto;
    }

    private KnowledgePoint kp(long id, String name) {
        KnowledgePoint kp = new KnowledgePoint();
        kp.setId(id);
        kp.setName(name);
        return kp;
    }

    private Question question(long id, String content) {
        Question question = new Question();
        question.setId(id);
        question.setType(1);
        question.setContent(content);
        question.setOptions("[\"A\",\"B\"]");
        question.setAnswer("A");
        question.setDifficulty(2);
        return question;
    }

    // ---------------- 新增 ----------------

    @Test
    @DisplayName("知识点不存在 → NOT_FOUND，且不写库")
    void create_unknownKnowledgePoint() {
        when(knowledgePointMapper.selectByIds(List.of(1L, 2L))).thenReturn(List.of(kp(1L, "极限")));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(dto("题干", "[\"A\",\"B\"]", List.of(1L, 2L))));
        assertEquals(ErrorCode.NOT_FOUND, e.getErrorCode());
        verify(questionMapper, never()).insert(any());
    }

    @Test
    @DisplayName("题干重复（唯一索引冲突）→ CONFLICT")
    void create_duplicateContent() {
        when(knowledgePointMapper.selectByIds(List.of())).thenReturn(List.of());
        when(questionMapper.insert(any())).thenThrow(new DuplicateKeyException("uk_content_hash"));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(dto("重复题干", null, List.of())));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    @Test
    @DisplayName("选项不是合法 JSON → 直接拒绝，避免脏数据进库")
    void create_invalidOptions() {
        when(knowledgePointMapper.selectByIds(List.of())).thenReturn(List.of());

        assertThrows(IllegalArgumentException.class,
                () -> service.create(dto("题干", "A.B.C.D", List.of())));
        verify(questionMapper, never()).insert(any());
    }

    @Test
    @DisplayName("新增成功：主表 + 知识点关联都写入，返回体带答案")
    void create_success() {
        when(knowledgePointMapper.selectByIds(List.of(1L, 2L)))
                .thenReturn(List.of(kp(1L, "极限"), kp(2L, "导数")));
        doAnswer(invocation -> {
            ((Question) invocation.getArgument(0)).setId(100L);
            return 1;
        }).when(questionMapper).insert(any());
        when(questionMapper.selectKpIds(100L)).thenReturn(List.of(1L, 2L));

        QuestionVO vo = service.create(dto("求 lim", "[\"A\",\"B\"]", List.of(1L, 2L, 1L)));

        assertEquals(100L, vo.getId());
        assertEquals("A", vo.getAnswer());
        assertEquals(List.of("极限", "导数"), vo.getKpNames());
        // 重复传入的 kpId 应被去重，只插两条关联
        verify(questionMapper).insertQuestionKp(100L, 1L);
        verify(questionMapper).insertQuestionKp(100L, 2L);
    }

    // ---------------- 修改 ----------------

    @Test
    @DisplayName("修改不存在的题目 → NOT_FOUND")
    void update_notFound() {
        when(questionMapper.selectById(9L)).thenReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.update(9L, dto("题干", null, List.of())));
        assertEquals(ErrorCode.NOT_FOUND, e.getErrorCode());
    }

    @Test
    @DisplayName("改成与另一道题相同的题干 → CONFLICT")
    void update_duplicateContent() {
        when(questionMapper.selectById(1L)).thenReturn(question(1L, "旧题干"));
        when(knowledgePointMapper.selectByIds(List.of())).thenReturn(List.of());
        when(questionMapper.selectByContentHash(any())).thenReturn(question(2L, "新题干"));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.update(1L, dto("新题干", null, List.of())));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
        verify(questionMapper, never()).update(any());
    }

    @Test
    @DisplayName("修改公共题题干或答案 → 清理旧的公共与个人 AI 讲解缓存")
    void update_contentOrAnswerClearsAiExplanationCache() {
        Question existing = question(1L, "旧题干");
        existing.setAnalysis("旧解析");
        when(questionMapper.selectById(1L)).thenReturn(existing);
        when(knowledgePointMapper.selectByIds(List.of())).thenReturn(List.of());
        when(questionMapper.selectByContentHash(any())).thenReturn(existing);
        when(questionMapper.selectKpIds(1L)).thenReturn(List.of());

        QuestionCreateDTO changed = dto("新题干", "[\"A\",\"B\"]", List.of());
        changed.setAnswer("B");
        service.update(1L, changed);

        verify(aiExplanationMapper).deletePublicByQuestionId(1L);
        verify(aiExplanationMapper).deleteByQuestionId(1L);
    }

    @Test
    @DisplayName("仅修改公共题难度 → 保留现有 AI 讲解缓存不误删")
    void update_difficultyOnlyKeepsAiExplanationCache() {
        Question existing = question(1L, "题干");
        existing.setAnalysis("解析");
        when(questionMapper.selectById(1L)).thenReturn(existing);
        when(knowledgePointMapper.selectByIds(List.of())).thenReturn(List.of());
        when(questionMapper.selectByContentHash(any())).thenReturn(existing);
        when(questionMapper.selectKpIds(1L)).thenReturn(List.of());

        QuestionCreateDTO sameContent = dto("题干", "[\"A\",\"B\"]", List.of());
        sameContent.setDifficulty(3);
        service.update(1L, sameContent);

        verify(aiExplanationMapper, never()).deletePublicByQuestionId(anyLong());
        verify(aiExplanationMapper, never()).deleteByQuestionId(anyLong());
    }

    // ---------------- 查询 ----------------

    @Test
    @DisplayName("详情不存在 → NOT_FOUND")
    void detail_notFound() {
        when(questionMapper.selectById(5L)).thenReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.detail(5L));
        assertEquals(ErrorCode.NOT_FOUND, e.getErrorCode());
    }

    @Test
    @DisplayName("分页结果为空时不再查知识点，避免 IN () 空查询")
    void page_emptyRows() {
        QuestionQueryDTO query = new QuestionQueryDTO();
        query.setPage(1);
        query.setSize(10);
        when(questionMapper.selectPage(isNull(), eq(0), eq(10))).thenReturn(List.of());
        when(questionMapper.countTotal(isNull())).thenReturn(0L);

        assertNotNull(service.page(query));
        verify(questionMapper, never()).selectKpRowsByQuestionIds(any());
    }

    @Test
    @DisplayName("相似题数量上限：请求 100 条也只取 8 条")
    void similar_clampsLimit() {
        when(knowledgePointMapper.selectByName("极限")).thenReturn(kp(5L, "极限"));
        when(questionMapper.selectRandomByKp(5L, null, 8))
                .thenReturn(List.of(question(1L, "题1"), question(2L, "题2")));
        when(questionMapper.selectKpIds(anyLong())).thenReturn(List.of(5L));
        when(knowledgePointMapper.selectByIds(List.of(5L))).thenReturn(List.of(kp(5L, "极限")));

        List<QuestionVO> result = service.similar(List.of("极限"), 100);

        assertEquals(2, result.size());
        verify(questionMapper).selectRandomByKp(5L, null, 8);
    }

    @Test
    @DisplayName("相似题：知识点都匹配不上时退回全库随机")
    void similar_fallbackToGlobal() {
        when(knowledgePointMapper.selectByName("不存在")).thenReturn(null);
        when(questionMapper.selectRandomByKp(isNull(), isNull(), anyInt()))
                .thenReturn(List.of(question(3L, "题3")));
        when(questionMapper.selectKpIds(3L)).thenReturn(List.of());

        List<QuestionVO> result = service.similar(List.of("不存在"), 2);

        assertEquals(1, result.size());
        assertTrue(result.get(0).getKpNames().isEmpty());
    }
}
