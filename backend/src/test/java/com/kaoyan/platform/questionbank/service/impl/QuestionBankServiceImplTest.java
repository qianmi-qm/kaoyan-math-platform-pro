package com.kaoyan.platform.questionbank.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaoyan.platform.ai.mapper.AiExplanationMapper;
import com.kaoyan.platform.ai.service.QuestionExtractionService;
import com.kaoyan.platform.ai.vo.QuestionExtractResult;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import com.kaoyan.platform.common.result.PageVO;
import com.kaoyan.platform.common.support.Hashing;
import com.kaoyan.platform.question.entity.KnowledgePoint;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.KnowledgePointMapper;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import com.kaoyan.platform.question.service.QuestionService;
import com.kaoyan.platform.question.vo.ImportResultVO;
import com.kaoyan.platform.questionbank.dto.QuestionBankSaveDTO;
import com.kaoyan.platform.questionbank.vo.OwnedQuestionVO;
import com.kaoyan.platform.questionbank.vo.QuestionDraftVO;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;

/**
 * 自建题库业务测试：重点覆盖"越权"和"参数校验"这两类改代码最容易漏的点。
 * 不连库，Mapper 全部 Mock。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("我的题库业务")
class QuestionBankServiceImplTest {

    private static final Long USER_ID = 7L;

    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private KnowledgePointMapper knowledgePointMapper;
    @Mock
    private QuestionService questionService;
    @Mock
    private QuestionExtractionService questionExtractionService;
    @Mock
    private AiExplanationMapper aiExplanationMapper;

    private QuestionBankServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new QuestionBankServiceImpl(questionMapper, knowledgePointMapper,
                questionService, questionExtractionService, aiExplanationMapper, new ObjectMapper());
    }

    private QuestionBankSaveDTO dto(int type, String content, List<String> options) {
        QuestionBankSaveDTO dto = new QuestionBankSaveDTO();
        dto.setType(type);
        dto.setContent(content);
        dto.setOptions(options);
        dto.setAnswer("A");
        dto.setAnalysis("解析");
        dto.setDifficulty(2);
        dto.setKpIds(List.of());
        return dto;
    }

    private Question question(long id, Long ownerId) {
        Question question = new Question();
        question.setId(id);
        question.setType(1);
        question.setContent("题干");
        question.setOptions("[\"A\",\"B\"]");
        question.setAnswer("A");
        question.setDifficulty(2);
        question.setOwnerId(ownerId);
        return question;
    }

    // ---------------- 创建校验 ----------------

    @Test
    @DisplayName("Excel 导入：按 ownerId 委托给个人题库导入，不碰公共题库")
    void importExcel_delegatesToUserScopedImport() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "q.xlsx",
                "application/vnd.ms-excel", new byte[]{1, 2, 3});
        ImportResultVO expected = new ImportResultVO();
        expected.setImported(2);
        when(questionService.importExcelForUser(USER_ID, file)).thenReturn(expected);

        ImportResultVO actual = service.importExcel(USER_ID, file);

        assertSame(expected, actual);
        verify(questionService).importExcelForUser(USER_ID, file);
        verify(questionService, never()).importExcel(any());
    }

    @Test
    @DisplayName("题型不在 1/2/3 → PARAM_ERROR，且不写库")
    void create_rejectsInvalidType() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(USER_ID, dto(9, "题干", List.of("A", "B"))));

        assertEquals(ErrorCode.PARAM_ERROR, e.getErrorCode());
        verify(questionMapper, never()).insert(any());
    }

    @Test
    @DisplayName("题干为空 → PARAM_ERROR")
    void create_rejectsBlankContent() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(USER_ID, dto(1, "  ", List.of("A", "B"))));

        assertEquals(ErrorCode.PARAM_ERROR, e.getErrorCode());
    }

    @Test
    @DisplayName("单选题少于 2 个选项 → PARAM_ERROR")
    void create_singleChoiceRequiresTwoOptions() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(USER_ID, dto(1, "题干", List.of("A"))));

        assertEquals(ErrorCode.PARAM_ERROR, e.getErrorCode());
        verify(questionMapper, never()).insert(any());
    }

    @Test
    @DisplayName("保存成功：owner_id 为当前用户，题干哈希带用户前缀")
    void create_setsOwnerAndUserScopedHash() {
        doAnswer(invocation -> {
            ((Question) invocation.getArgument(0)).setId(100L);
            return 1;
        }).when(questionMapper).insert(any());

        OwnedQuestionVO vo = service.create(USER_ID, dto(1, " 求极限 ", List.of("A", "B")));

        assertEquals(100L, vo.getId());
        ArgumentCaptor<Question> captor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insert(captor.capture());
        assertEquals(USER_ID, captor.getValue().getOwnerId());
        assertEquals("求极限", captor.getValue().getContent());
        assertEquals(Hashing.sha256Hex("u" + USER_ID + "|求极限"),
                captor.getValue().getContentHash());
    }

    // ---------------- 越权 ----------------

    @Test
    @DisplayName("编辑别人的题 → 4030，且不更新")
    void update_rejectsNonOwner() {
        when(questionMapper.selectById(5L)).thenReturn(question(5L, 99L));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.update(USER_ID, 5L, dto(1, "新题干", List.of("A", "B"))));

        assertEquals(ErrorCode.FORBIDDEN, e.getErrorCode());
        verify(questionMapper, never()).update(any());
    }

    @Test
    @DisplayName("修改个人题干或答案 → 清理旧的用户 AI 讲解缓存")
    void update_contentOrAnswerClearsUserAiExplanationCache() {
        Question existing = question(5L, USER_ID);
        existing.setAnalysis("解析");
        when(questionMapper.selectById(5L)).thenReturn(existing);
        when(questionMapper.selectByContentHash(any())).thenReturn(existing);

        QuestionBankSaveDTO changed = dto(1, "新题干", List.of("A", "B"));
        changed.setAnswer("B");
        service.update(USER_ID, 5L, changed);

        verify(aiExplanationMapper).deleteByQuestionId(5L);
    }

    @Test
    @DisplayName("删除别人的题 → 4030，且不删除")
    void delete_rejectsNonOwner() {
        when(questionMapper.selectById(5L)).thenReturn(question(5L, 99L));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.delete(USER_ID, 5L));

        assertEquals(ErrorCode.FORBIDDEN, e.getErrorCode());
        verify(questionMapper, never()).deleteById(anyLong(), anyLong());
    }

    @Test
    @DisplayName("已有做题记录的题不能物理删除 → CONFLICT")
    void delete_rejectsQuestionWithPracticeRecords() {
        when(questionMapper.selectById(5L)).thenReturn(question(5L, USER_ID));
        doThrow(new DataIntegrityViolationException("fk_pr_question"))
                .when(questionMapper).deleteById(5L, USER_ID);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.delete(USER_ID, 5L));

        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    // ---------------- 列表只返回本人 ----------------

    @Test
    @DisplayName("我的题库：SQL 只按当前用户 id 查，分页元数据正确")
    void mine_queriesOnlyCurrentUser() {
        when(questionMapper.selectMine(USER_ID, 0, 10))
                .thenReturn(List.of(question(1L, USER_ID)));
        when(questionMapper.countMine(USER_ID)).thenReturn(1L);
        when(questionMapper.selectKpRowsByQuestionIds(anyList())).thenReturn(List.of());

        PageVO<OwnedQuestionVO> page = service.mine(USER_ID, 1, 10);

        assertEquals(1, page.getList().size());
        assertEquals(1L, page.getTotal());
        verify(questionMapper).selectMine(USER_ID, 0, 10);
    }

    // ---------------- 识别草稿 ----------------

    @Test
    @DisplayName("识别草稿：选项非空按单选题，解析固定为空，知识点名映射为 id")
    void extract_mapsVisionResultToDraft() {
        MockMultipartFile file = new MockMultipartFile("file", "q.jpg", "image/jpeg", new byte[]{1});
        QuestionExtractResult result = QuestionExtractResult.builder()
                .type(1)
                .content("求极限")
                .options(List.of("A. 0", "B. 1"))
                .answer("A")
                .difficulty(3)
                .knowledgePoints(List.of("极限", "题库里没有的分类"))
                .build();
        when(questionExtractionService.extract(USER_ID, file)).thenReturn(result);
        KnowledgePoint kp = new KnowledgePoint();
        kp.setId(3L);
        kp.setName("极限");
        when(knowledgePointMapper.selectByName("极限")).thenReturn(kp);
        when(knowledgePointMapper.selectByName("题库里没有的分类")).thenReturn(null);

        QuestionDraftVO draft = service.extract(USER_ID, file);

        assertEquals(1, draft.getType());
        assertEquals("求极限", draft.getContent());
        assertEquals(List.of("A. 0", "B. 1"), draft.getOptions());
        // 题库录入只做转写：解析必须为空，交由用户自己填写
        assertEquals("", draft.getAnalysis());
        assertEquals(List.of(3L), draft.getKpIds());
        assertEquals(3, draft.getDifficulty());
    }

    @Test
    @DisplayName("识别没有选项时按填空题草稿返回")
    void extract_defaultsToFillWhenNoOptions() {
        MockMultipartFile file = new MockMultipartFile("file", "q.jpg", "image/jpeg", new byte[]{1});
        when(questionExtractionService.extract(USER_ID, file)).thenReturn(
                QuestionExtractResult.builder()
                        .type(2).content("填空题").options(List.of())
                        .answer("0").difficulty(2).build());

        QuestionDraftVO draft = service.extract(USER_ID, file);

        assertEquals(2, draft.getType());
        assertEquals(List.of(), draft.getKpIds());
        assertEquals("", draft.getAnalysis());
        verify(knowledgePointMapper, never()).selectByName(isNull());
    }
}
