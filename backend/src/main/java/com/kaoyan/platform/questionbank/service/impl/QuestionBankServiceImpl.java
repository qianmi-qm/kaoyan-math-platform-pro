package com.kaoyan.platform.questionbank.service.impl;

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
import com.kaoyan.platform.question.mapper.QuestionKpRow;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import com.kaoyan.platform.question.service.QuestionService;
import com.kaoyan.platform.question.vo.ImportResultVO;
import com.kaoyan.platform.questionbank.dto.QuestionBankSaveDTO;
import com.kaoyan.platform.questionbank.service.QuestionBankService;
import com.kaoyan.platform.questionbank.vo.OwnedQuestionVO;
import com.kaoyan.platform.questionbank.vo.QuestionDraftVO;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 用户自建题库。
 *
 * <p>可见性只有一条规则：公共题 owner_id 为 NULL，自建题 owner_id 为创建者；
 * 读列表和练习选题都按「公共 + 自己」过滤，不做任何公开/审核流转。
 *
 * <p>content_hash 为什么带用户前缀：公共题用 SHA-256(题干) 做导入幂等，
 * 如果自建题也直接哈希题干，两个用户拍了同一道题就会撞唯一索引。
 * 拼上 "u{userId}|" 后，不同用户的相同题干得到不同哈希，互不影响；
 * 同一用户重复保存同一题干仍会被唯一索引挡住，避免自己库内重复。
 */
@Service
public class QuestionBankServiceImpl implements QuestionBankService {

    private static final int MAX_PAGE_SIZE = 50;

    private final QuestionMapper questionMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final QuestionService questionService;
    private final QuestionExtractionService questionExtractionService;
    private final AiExplanationMapper aiExplanationMapper;
    private final ObjectMapper objectMapper;

    public QuestionBankServiceImpl(QuestionMapper questionMapper,
                                   KnowledgePointMapper knowledgePointMapper,
                                   QuestionService questionService,
                                   QuestionExtractionService questionExtractionService,
                                   AiExplanationMapper aiExplanationMapper,
                                   ObjectMapper objectMapper) {
        this.questionMapper = questionMapper;
        this.knowledgePointMapper = knowledgePointMapper;
        this.questionService = questionService;
        this.questionExtractionService = questionExtractionService;
        this.aiExplanationMapper = aiExplanationMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public ImportResultVO importExcel(Long userId, MultipartFile file) throws IOException {
        // 复用管理员的解析与校验逻辑，ownerId 非空即写入个人题库
        return questionService.importExcelForUser(userId, file);
    }

    @Override
    public QuestionDraftVO extract(Long userId, MultipartFile file) {
        // 只做题目转写，不在这一步生成解析；每日次数限制与并发信号量都在服务内部
        QuestionExtractResult result = questionExtractionService.extract(userId, file);

        QuestionDraftVO draft = new QuestionDraftVO();
        draft.setType(result.getType() == null ? 2 : result.getType());
        draft.setContent(result.getContent());
        draft.setOptions(result.getOptions() == null ? List.of() : result.getOptions());
        draft.setAnswer(result.getAnswer());
        // 解析固定留空，避免模型产出的解题文字混进用户题库；由用户确认时自行填写
        draft.setAnalysis("");
        draft.setKpIds(resolveKpIds(result.getKnowledgePoints()));
        draft.setDifficulty(result.getDifficulty() == null ? 2 : result.getDifficulty());
        return draft;
    }

    @Override
    @Transactional
    public OwnedQuestionVO create(Long userId, QuestionBankSaveDTO dto) {
        String optionsJson = validateAndWriteOptions(dto);
        List<Long> kpIds = normalizeKpIds(dto.getKpIds());

        Question question = new Question();
        question.setType(dto.getType());
        question.setContent(dto.getContent().trim());
        question.setOptions(optionsJson);
        question.setAnswer(dto.getAnswer().trim());
        question.setAnalysis(blankToNull(dto.getAnalysis()));
        question.setDifficulty(dto.getDifficulty());
        question.setOwnerId(userId);
        question.setContentHash(ownerHash(userId, dto.getContent()));
        try {
            questionMapper.insert(question);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.CONFLICT, "你的题库里已有相同题干的题目");
        }
        for (Long kpId : kpIds) {
            questionMapper.insertQuestionKp(question.getId(), kpId);
        }
        return toVO(question, kpIds);
    }

    @Override
    public PageVO<OwnedQuestionVO> mine(Long userId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));
        List<Question> rows = questionMapper.selectMine(userId, (safePage - 1) * safeSize, safeSize);
        long total = questionMapper.countMine(userId);

        List<Long> ids = rows.stream().map(Question::getId).toList();
        Map<Long, List<Long>> kpIdsByQuestion = new HashMap<>();
        Map<Long, KnowledgePoint> kpById = new HashMap<>();
        if (!ids.isEmpty()) {
            for (QuestionKpRow row : questionMapper.selectKpRowsByQuestionIds(ids)) {
                kpIdsByQuestion.computeIfAbsent(row.getQuestionId(), key -> new ArrayList<>())
                        .add(row.getKpId());
            }
            List<Long> allKpIds = kpIdsByQuestion.values().stream()
                    .flatMap(List::stream).distinct().toList();
            if (!allKpIds.isEmpty()) {
                for (KnowledgePoint kp : knowledgePointMapper.selectByIds(allKpIds)) {
                    kpById.put(kp.getId(), kp);
                }
            }
        }
        List<OwnedQuestionVO> list = new ArrayList<>(rows.size());
        for (Question question : rows) {
            list.add(toVO(question,
                    kpIdsByQuestion.getOrDefault(question.getId(), List.of()), kpById));
        }
        return new PageVO<>(list, total, safePage, safeSize);
    }

    @Override
    @Transactional
    public OwnedQuestionVO update(Long userId, Long id, QuestionBankSaveDTO dto) {
        Question existing = requireOwned(userId, id);
        String optionsJson = validateAndWriteOptions(dto);
        List<Long> kpIds = normalizeKpIds(dto.getKpIds());

        String hash = ownerHash(userId, dto.getContent());
        Question duplicate = questionMapper.selectByContentHash(hash);
        if (duplicate != null && !duplicate.getId().equals(id)) {
            throw new BusinessException(ErrorCode.CONFLICT, "你的题库里已有相同题干的题目");
        }

        String nextContent = dto.getContent().trim();
        String nextAnswer = dto.getAnswer().trim();
        String nextAnalysis = blankToNull(dto.getAnalysis());
        boolean explanationStale = !Objects.equals(existing.getContent(), nextContent)
                || !Objects.equals(existing.getOptions(), optionsJson)
                || !Objects.equals(existing.getAnswer(), nextAnswer)
                || !Objects.equals(existing.getAnalysis(), nextAnalysis);

        existing.setType(dto.getType());
        existing.setContent(nextContent);
        existing.setOptions(optionsJson);
        existing.setAnswer(nextAnswer);
        existing.setAnalysis(nextAnalysis);
        existing.setDifficulty(dto.getDifficulty());
        existing.setContentHash(hash);
        questionMapper.update(existing);
        questionMapper.deleteQuestionKp(id);
        for (Long kpId : kpIds) {
            questionMapper.insertQuestionKp(id, kpId);
        }
        if (explanationStale) {
            aiExplanationMapper.deleteByQuestionId(id);
        }
        return toVO(existing, kpIds);
    }

    @Override
    @Transactional
    public void delete(Long userId, Long id) {
        requireOwned(userId, id);
        questionMapper.deleteQuestionKp(id);
        try {
            if (questionMapper.deleteById(id, userId) == 0) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "题目不存在：" + id);
            }
        } catch (DataIntegrityViolationException e) {
            // practice_record 对 question 有外键：已经练过的题不能物理删除，
            // 否则会连带破坏做题记录、错题本和统计口径
            throw new BusinessException(ErrorCode.CONFLICT, "该题已有做题记录，不能删除");
        }
    }

    private Question requireOwned(Long userId, Long id) {
        Question question = questionMapper.selectById(id);
        if (question == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "题目不存在：" + id);
        }
        if (!userId.equals(question.getOwnerId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能操作自己的题目");
        }
        return question;
    }

    private String validateAndWriteOptions(QuestionBankSaveDTO dto) {
        if (dto == null || dto.getType() == null || dto.getType() < 1 || dto.getType() > 3) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "题型必须为 1/2/3");
        }
        if (dto.getContent() == null || dto.getContent().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "题干不能为空");
        }
        // 判分依赖答案：所有题型都要求有答案，否则保存后也练不了
        if (dto.getAnswer() == null || dto.getAnswer().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "答案不能为空");
        }
        if (dto.getDifficulty() == null || dto.getDifficulty() < 1 || dto.getDifficulty() > 3) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "难度必须为 1/2/3");
        }
        if (dto.getType() == 1) {
            List<String> options = dto.getOptions();
            long valid = options == null ? 0
                    : options.stream().filter(value -> value != null && !value.isBlank()).count();
            if (valid < 2) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "单选题至少需要 2 个选项");
            }
            List<String> cleaned = options.stream()
                    .filter(value -> value != null && !value.isBlank())
                    .map(String::trim)
                    .toList();
            return writeJson(cleaned);
        }
        return null;
    }

    private List<Long> normalizeKpIds(List<Long> kpIds) {
        if (kpIds == null || kpIds.isEmpty()) {
            return List.of();
        }
        List<Long> distinct = List.copyOf(new LinkedHashSet<>(kpIds));
        if (knowledgePointMapper.selectByIds(distinct).size() != distinct.size()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "存在不存在的知识点 id");
        }
        return distinct;
    }

    private List<Long> resolveKpIds(List<String> names) {
        if (names == null || names.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            KnowledgePoint kp = knowledgePointMapper.selectByName(name.trim());
            // 模型可能给出题库里没有的名字，直接忽略即可，不能因此让整个识别失败
            if (kp != null) {
                ids.add(kp.getId());
            }
        }
        return List.copyOf(ids);
    }

    /**
     * 与数据库口径保持一致：SHA2(CONCAT('u', owner_id, '|', TRIM(content)), 256)。
     * 这里用 Java 计算是为了不依赖具体数据库函数，也便于单测。
     */
    private String ownerHash(Long userId, String content) {
        return Hashing.sha256Hex("u" + userId + "|" + content.trim());
    }

    private String writeJson(List<String> options) {
        try {
            return objectMapper.writeValueAsString(options);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "选项序列化失败");
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private OwnedQuestionVO toVO(Question question, List<Long> kpIds) {
        Map<Long, KnowledgePoint> kpById = new HashMap<>();
        if (!kpIds.isEmpty()) {
            for (KnowledgePoint kp : knowledgePointMapper.selectByIds(kpIds)) {
                kpById.put(kp.getId(), kp);
            }
        }
        return toVO(question, kpIds, kpById);
    }

    private OwnedQuestionVO toVO(Question question, List<Long> kpIds,
                                 Map<Long, KnowledgePoint> kpById) {
        OwnedQuestionVO vo = new OwnedQuestionVO();
        vo.setId(question.getId());
        vo.setType(question.getType());
        vo.setContent(question.getContent());
        vo.setOptions(question.getOptions());
        vo.setAnswer(question.getAnswer());
        vo.setAnalysis(question.getAnalysis());
        vo.setDifficulty(question.getDifficulty());
        vo.setCreatedAt(question.getCreatedAt());
        vo.setKpIds(kpIds);
        vo.setKpNames(kpIds.stream()
                .map(kpById::get)
                .filter(Objects::nonNull)
                .map(KnowledgePoint::getName)
                .toList());
        return vo;
    }
}
