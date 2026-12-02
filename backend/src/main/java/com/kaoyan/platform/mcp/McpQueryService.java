package com.kaoyan.platform.mcp;

import com.kaoyan.platform.practice.entity.PracticeRecord;
import com.kaoyan.platform.practice.mapper.PracticeRecordMapper;
import com.kaoyan.platform.question.entity.KnowledgePoint;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.KnowledgePointMapper;
import com.kaoyan.platform.question.mapper.QuestionKpRow;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import com.kaoyan.platform.review.entity.ReviewSchedule;
import com.kaoyan.platform.review.mapper.ReviewScheduleMapper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * MCP 工具的查询实现。
 *
 * <p>全部只读、全部以 userId 为第一条件：MCP 会被外部 AI 客户端调用，
 * 任何"从参数里取用户"的设计都是越权入口，这里所有方法签名都只接受
 * 由服务端注入的 userId。
 *
 * <p>不新增表、不新增 SQL：复用练习记录与复习计划现有的 mapper，
 * 这样 MCP 返回的数字和网页端报告是同一份来源，不会出现两套口径。
 */
@Service
public class McpQueryService {

    /** 知识点至少要有这么多样本才参与"最弱"排名，避免一道题定生死 */
    private static final int MIN_SAMPLES = 2;

    private final PracticeRecordMapper practiceRecordMapper;
    private final ReviewScheduleMapper reviewScheduleMapper;
    private final QuestionMapper questionMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final McpProperties properties;

    public McpQueryService(PracticeRecordMapper practiceRecordMapper,
                           ReviewScheduleMapper reviewScheduleMapper,
                           QuestionMapper questionMapper,
                           KnowledgePointMapper knowledgePointMapper,
                           McpProperties properties) {
        this.practiceRecordMapper = practiceRecordMapper;
        this.reviewScheduleMapper = reviewScheduleMapper;
        this.questionMapper = questionMapper;
        this.knowledgePointMapper = knowledgePointMapper;
        this.properties = properties;
    }

    public Map<String, Object> mastery(Long userId, String period) {
        int days = "30d".equalsIgnoreCase(period) ? 30 : 7;
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(days - 1L);
        List<PracticeRecord> records =
                practiceRecordMapper.selectByUserAndDateRange(userId, from, today);
        List<PracticeRecord> graded = records.stream()
                .filter(record -> record.getIsCorrect() != null)
                .toList();
        int total = graded.size();
        long correct = graded.stream()
                .filter(record -> Boolean.TRUE.equals(record.getIsCorrect()))
                .count();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("period", days + "d");
        result.put("from", from.toString());
        result.put("to", today.toString());
        result.put("gradedCount", total);
        result.put("correctCount", correct);
        result.put("wrongCount", total - correct);
        result.put("correctRate", total == 0 ? 0 : round((double) correct / total));
        result.put("weakest", weakestKnowledgePoints(graded));
        return result;
    }

    public Map<String, Object> reviewPlan(Long userId, int limit) {
        LocalDate today = LocalDate.now();
        List<ReviewSchedule> due = reviewScheduleMapper.selectDue(userId, today);
        int safeLimit = Math.min(Math.max(1, limit), properties.getReviewPlanLimit());
        List<ReviewSchedule> picked = due.size() > safeLimit ? due.subList(0, safeLimit) : due;

        Map<Long, Question> questionById = new HashMap<>();
        if (!picked.isEmpty()) {
            List<Long> ids = picked.stream().map(ReviewSchedule::getQuestionId).distinct().toList();
            for (Question question : questionMapper.selectByIds(ids)) {
                questionById.put(question.getId(), question);
            }
        }

        List<Map<String, Object>> items = new ArrayList<>(picked.size());
        for (ReviewSchedule schedule : picked) {
            Question question = questionById.get(schedule.getQuestionId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("questionId", schedule.getQuestionId());
            item.put("contentBrief", brief(question == null ? null : question.getContent()));
            item.put("difficulty", schedule.getDifficulty());
            item.put("stability", schedule.getStability());
            item.put("nextReviewDate", schedule.getNextReviewDate() == null
                    ? null : schedule.getNextReviewDate().toString());
            items.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("today", today.toString());
        result.put("dueCount", due.size());
        result.put("items", items);
        return result;
    }

    private List<Map<String, Object>> weakestKnowledgePoints(List<PracticeRecord> graded) {
        if (graded.isEmpty()) {
            return List.of();
        }
        Set<Long> questionIds = new HashSet<>();
        graded.forEach(record -> questionIds.add(record.getQuestionId()));
        Map<Long, Set<Long>> kpByQuestion = new HashMap<>();
        for (QuestionKpRow row : questionMapper.selectKpRowsByQuestionIds(
                new ArrayList<>(questionIds))) {
            kpByQuestion.computeIfAbsent(row.getQuestionId(), key -> new HashSet<>())
                    .add(row.getKpId());
        }

        Map<Long, int[]> stat = new HashMap<>();
        for (PracticeRecord record : graded) {
            for (Long kpId : kpByQuestion.getOrDefault(record.getQuestionId(), Set.of())) {
                int[] counter = stat.computeIfAbsent(kpId, key -> new int[2]);
                counter[0]++;
                if (!Boolean.TRUE.equals(record.getIsCorrect())) {
                    counter[1]++;
                }
            }
        }

        List<Map.Entry<Long, int[]>> ranked = stat.entrySet().stream()
                .filter(entry -> entry.getValue()[0] >= MIN_SAMPLES)
                .sorted(Comparator.comparingDouble(
                        (Map.Entry<Long, int[]> entry) ->
                                (double) entry.getValue()[1] / entry.getValue()[0]).reversed())
                .limit(3)
                .toList();
        if (ranked.isEmpty()) {
            return List.of();
        }

        Map<Long, String> nameById = new HashMap<>();
        for (KnowledgePoint kp : knowledgePointMapper.selectByIds(
                ranked.stream().map(Map.Entry::getKey).toList())) {
            nameById.put(kp.getId(), kp.getName());
        }

        List<Map<String, Object>> result = new ArrayList<>(ranked.size());
        for (Map.Entry<Long, int[]> entry : ranked) {
            int samples = entry.getValue()[0];
            int wrong = entry.getValue()[1];
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("kpId", entry.getKey());
            item.put("kpName", nameById.getOrDefault(entry.getKey(), "未命名知识点"));
            item.put("samples", samples);
            item.put("wrong", wrong);
            item.put("wrongRate", round((double) wrong / samples));
            result.add(item);
        }
        return result;
    }

    private static double round(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    private static String brief(String content) {
        if (content == null) {
            return "";
        }
        String trimmed = content.strip();
        return trimmed.length() <= 80 ? trimmed : trimmed.substring(0, 80) + "…";
    }
}
