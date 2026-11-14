package com.kaoyan.platform.review.service.impl;

import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import com.kaoyan.platform.common.support.CurrentUser;
import com.kaoyan.platform.question.entity.Question;
import com.kaoyan.platform.question.mapper.QuestionMapper;
import com.kaoyan.platform.review.domain.EbbinghausScheduler;
import com.kaoyan.platform.review.domain.SpacedRepetitionScheduler;
import com.kaoyan.platform.review.entity.ReviewSchedule;
import com.kaoyan.platform.review.mapper.ReviewScheduleMapper;
import com.kaoyan.platform.review.service.ReviewService;
import com.kaoyan.platform.review.vo.ReviewStatsVO;
import com.kaoyan.platform.review.vo.ReviewTaskVO;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 复习队列（L5）的业务入口：入队、取今日到期、提交结果推进、统计。
 *
 * <p>在链路中的位置：
 * <pre>
 *   答错（练习提交 / 大题自评）
 *        └─> PracticeServiceImpl → reviewService.enqueueIfWrong → upsertActive（单条 SQL 幂等入队）
 *   GET  /reviews/today        → todayList   （批量取题，避免 N+1）
 *   POST /reviews/{id}/result  → submitResult（按 DSR 推进一步，写回 difficulty/stability/nextReviewDate）
 *   GET  /reviews/stats        → stats
 * </pre>
 *
 * <p>关于 @Transactional，下面两个写方法都加了，几个容易踩的点必须说清：
 * <ul>
 *   <li>只有 public 方法上的注解才会被 Spring 代理拦截。写在 private / 包级方法上
 *       不会报错、也不会生效 —— 这是最难排查的一类"事务失效"。</li>
 *   <li>同类内部自调用（this.otherMethod()）不走代理，哪怕被调方法标了
 *       @Transactional 也不会开新事务。要拆到另一个 Bean，或注入自身代理。</li>
 *   <li>默认只有 RuntimeException / Error 才回滚，受检异常不回滚。
 *       这里的 BusinessException 继承 RuntimeException，所以业务校验失败能正常回滚。</li>
 *   <li>事务里不要做 HTTP、LLM、MQ 等远程调用：数据库连接会被一直占着，
 *       对方超时会把连接池拖死。本项目 AI 讲解是独立接口，没有放进这里。</li>
 * </ul>
 *
 * <p>两个刻意的实现口径：
 * <ul>
 *   <li>时间统一走注入的 Clock，而不是 LocalDate.now()：单测能把"今天"钉死，
 *       跨天/跨时区的复习周期用例不必改系统时间。</li>
 *   <li>stage 只保留给统计展示，真正的间隔完全由 DSR 的 stability 决定。</li>
 * </ul>
 */
@Service
public class ReviewServiceImpl implements ReviewService {

    /** 与 ReviewScheduleMapper.xml 里 selectDue 的 LIMIT 保持一致 */
    static final int TODAY_LIST_LIMIT = 200;

    private final ReviewScheduleMapper reviewScheduleMapper;
    private final QuestionMapper questionMapper;
    private final CurrentUser currentUser;
    private final Clock clock;

    public ReviewServiceImpl(ReviewScheduleMapper reviewScheduleMapper,
                             QuestionMapper questionMapper,
                             CurrentUser currentUser,
                             Clock clock) {
        this.reviewScheduleMapper = reviewScheduleMapper;
        this.questionMapper = questionMapper;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /**
     * 「今日复习」列表：status=0 且 next_review_date &lt;= 今天，按到期日升序（最欠的排最前）。
     *
     * 输入是当前登录用户（由 CurrentUser 从 SecurityContext 取，不从请求参数传，
     * 否则用户可以改 id 看别人的队列）；输出是可直接渲染的 VO 列表，含题干/选项/答案/解析。
     *
     * 这里先取调度记录、再按 questionId 批量查题，是为了避免"每条记录查一次题"的 N+1：
     * 一次 20 条复习任务走 1 + 1 次查询，而不是 21 次。
     * 单次最多返回 200 条（SQL 层 LIMIT 兜底），超出部分由 stats 的 dueRemaining 提示。
     * distinct 是防御性的：正常情况一个用户同一题只有一条 active（由数据库唯一键保证），
     * 但历史脏数据可能存在重复，重复 id 传进 IN (...) 只是浪费，不会改变结果。
     */
    @Override
    public List<ReviewTaskVO> todayList() {
        Long userId = currentUser.getUserId();
        LocalDate today = LocalDate.now(clock);
        List<ReviewSchedule> schedules = reviewScheduleMapper.selectDue(userId, today);
        List<Long> questionIds = schedules.stream().map(ReviewSchedule::getQuestionId).distinct().toList();
        Map<Long, Question> questionById = new HashMap<>();
        if (!questionIds.isEmpty()) {
            for (Question question : questionMapper.selectByIds(questionIds)) {
                questionById.put(question.getId(), question);
            }
        }
        List<ReviewTaskVO> tasks = new ArrayList<>(schedules.size());
        for (ReviewSchedule schedule : schedules) {
            tasks.add(toVO(schedule, today, questionById.get(schedule.getQuestionId())));
        }
        return tasks;
    }

    /**
     * 提交一次复习结果，按 DSR 把这道题推到下一个状态。
     *
     * <p>输入：reviewId（不是 questionId，避免跨用户猜 id）+ remembered（用户自评是否想起）。
     * 输出：更新后的 VO，前端据此立刻刷新"下次复习日/是否已完成"。
     *
     * <p>推进顺序是有讲究的，不能调换：
     * <ol>
     *   <li>先用"旧 S + 距上次复习的天数"算出本次的保留率 R；</li>
     *   <li>再用这个 R 分别更新 S 和 D（R 必须反映"复习前"的记忆状态）；</li>
     *   <li>最后用新的 S 反推下次复习日。</li>
     * </ol>
     *
     * <p>事务边界：整个"读记录 → 算 → 写回"在一个事务里，
     * 写回语句自带 status = 0 条件（见 mapper），两次并发提交只有一个能改成功。
     * 这里没有远程调用，事务很短，不会长时间占连接。
     */
    @Override
    @Transactional
    public ReviewTaskVO submitResult(Long reviewId, boolean remembered) {
        ReviewSchedule schedule = reviewScheduleMapper.selectById(reviewId);
        if (schedule == null
                || !schedule.getUserId().equals(currentUser.getUserId())
                || schedule.getStatus() != ReviewSchedule.STATUS_ACTIVE) {
            // 不区分"不存在/不是你的/已完成"，避免泄露别人的任务 id
            throw new BusinessException(ErrorCode.NOT_FOUND, "复习任务不存在或已完成：" + reviewId);
        }
        LocalDate today = LocalDate.now(clock);
        if (schedule.getNextReviewDate() != null && schedule.getNextReviewDate().isAfter(today)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "还没到复习日期，不能提前提交");
        }
        // DSR：存量记录没有 difficulty/stability 时，先按旧 stage 折算一次，之后独立演进
        double difficulty = schedule.getDifficulty() != null
                ? schedule.getDifficulty() : SpacedRepetitionScheduler.INITIAL_DIFFICULTY;
        double stability = schedule.getStability() != null
                ? schedule.getStability() : SpacedRepetitionScheduler.stabilityFromLegacyStage(schedule.getStage());
        // 存量数据没有 lastReviewDate：假定按计划复习，取一个完整间隔估算保留率
        // （按计划复习时 R 正好落在 0.9，等于"既没超额记忆也没遗忘"的中性假设，
        //   比拍一个 0 或 1 更不容易让第一次 DSR 更新出现跳变）
        long elapsedDays = schedule.getLastReviewDate() != null
                ? ChronoUnit.DAYS.between(schedule.getLastReviewDate(), today)
                : SpacedRepetitionScheduler.intervalDays(stability);
        // R 必须先于 S/D 更新计算：它描述的是"这次复习之前"的记忆状态，
        // 一旦先更新 S 再算 R，等于用未来的稳定度评价过去，涨幅会被系统性低估
        double retention = SpacedRepetitionScheduler.retrievability(stability, elapsedDays);

        double newStability = SpacedRepetitionScheduler.nextStability(stability, difficulty, retention, remembered);
        double newDifficulty = SpacedRepetitionScheduler.nextDifficulty(difficulty, retention, remembered);

        // stage 只保留给统计展示用（"第 N 阶段"），不再参与毕业判定
        int stage = EbbinghausScheduler.nextStage(schedule.getStage(), remembered);
        schedule.setStage(stage);
        schedule.setDifficulty(newDifficulty);
        schedule.setStability(newStability);
        schedule.setLastReviewDate(today);
        // 毕业看的是"这次复习后能扛多久"，而不是走了几轮：
        // 间隔达到 180 天即退出队列，避免简单题被强制走满 5 轮、
        // 而难题即使已经很熟也必须再刷一遍
        if (SpacedRepetitionScheduler.isGraduated(newStability)) {
            schedule.setStatus(ReviewSchedule.STATUS_DONE);
            schedule.setCompletedAt(LocalDateTime.now(clock));
        } else {
            // 从"实际复习日"起算，错过几天不跳级（顺延而非补跳）
            schedule.setNextReviewDate(SpacedRepetitionScheduler.nextReviewDate(newStability, today));
        }
        // updateProgress 的 WHERE 带 status = 0（乐观并发控制的一种轻量写法）：
        // 两个标签页同时提交同一条任务时，后到的那条影响行数为 0，
        // 于是抛错让前端刷新，而不是把已经算过一轮的 S/D 再叠加一次。
        // 如果只按 id 更新（不加 status = 0），重复提交会让稳定度被推进两次，间隔直接失真。
        int updated = reviewScheduleMapper.updateProgress(schedule);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "复习任务已被处理，请刷新");
        }
        return toVO(schedule, today);
    }

    /**
     * 答错入队：一个用户一道题最多只有一条"待复习"记录。
     *
     * <p>被 PracticeServiceImpl.submit / selfEvaluate 调用（跨 Bean 调用，
     * 所以 @Transactional 会经过代理生效，默认 REQUIRED 传播会加入调用方已有的
     * 事务：答题记录写失败时，这条入队也一起回滚，不会出现"题没提交却进了复习队列"）。
     *
     * <p>为什么这里不做"先 select 再 insert"的判重：
     * 两个请求并发答错同一题时，两边都会查到 null，然后各插一条 —— 应用层判重
     * 天然有检查与写入之间的时间窗，只有数据库唯一约束才能堵住。
     * 具体实现见 mapper 的 upsertActive：UNIQUE(active_key) + ON DUPLICATE KEY UPDATE。
     *
     * <p>参数 userId 不从 CurrentUser 取而是显式传入：调用方已经解析过上下文，
     * 而自评/提交可能在同一事务里批量处理，显式传参让方法保持无隐式依赖、可测。
     */
    @Override
    @Transactional
    public void enqueueIfWrong(Long userId, Long questionId) {
        LocalDate today = LocalDate.now(clock);
        // UNIQUE(active_key) + ON DUPLICATE KEY UPDATE：并发答错也只会有一条 active
        // 已有 active 记录时走 UPDATE 分支，把它重置回 stage 0 / 今天到期 / 初始 D、S，
        // 语义是"这题又错了，之前攒的进度清零重来"
        reviewScheduleMapper.upsertActive(userId, questionId,
                SpacedRepetitionScheduler.firstReviewDate(today),
                SpacedRepetitionScheduler.INITIAL_DIFFICULTY,
                SpacedRepetitionScheduler.INITIAL_STABILITY);
    }

    /**
     * 复习统计：待复习总数、今日到期数、历史完成数、各 stage 积压分布。
     *
     * 四个计数各自一条 SQL（都命中 user_id 前缀索引），没有做单条 UNION 合并：
     * 数据量是"单个用户的复习记录"，几十到几千行，四条轻查询比一条复杂 SQL 更好维护；
     * 若将来变成全局看板才需要合并。
     * stage 分布只统计 status = 0，已完成记录不再参与积压展示。
     */
    @Override
    public ReviewStatsVO stats() {
        Long userId = currentUser.getUserId();
        LocalDate today = LocalDate.now(clock);
        ReviewStatsVO vo = new ReviewStatsVO();
        vo.setActiveTotal(reviewScheduleMapper.countActive(userId));
        long dueToday = reviewScheduleMapper.countDue(userId, today);
        vo.setDueToday(dueToday);
        // today 接口只返回前 200 条（保持"数组"契约不变），剩余数量通过 stats 暴露
        vo.setDueRemaining(Math.max(0, dueToday - TODAY_LIST_LIMIT));
        vo.setCompletedTotal(reviewScheduleMapper.countCompleted(userId));
        List<ReviewStatsVO.StageCount> byStage = new ArrayList<>();
        for (ReviewScheduleMapper.StageCount stageCount : reviewScheduleMapper.selectStageCounts(userId)) {
            ReviewStatsVO.StageCount item = new ReviewStatsVO.StageCount();
            item.setStage(stageCount.getStage());
            item.setCount(stageCount.getCount());
            byStage.add(item);
        }
        vo.setByStage(byStage);
        return vo;
    }

    private ReviewTaskVO toVO(ReviewSchedule schedule, LocalDate today) {
        return toVO(schedule, today, questionMapper.selectById(schedule.getQuestionId()));
    }

    private ReviewTaskVO toVO(ReviewSchedule schedule, LocalDate today, Question question) {
        ReviewTaskVO vo = new ReviewTaskVO();
        vo.setReviewId(schedule.getId());
        vo.setQuestionId(schedule.getQuestionId());
        vo.setStage(schedule.getStage());
        vo.setNextReviewDate(schedule.getNextReviewDate());
        vo.setOverdue(schedule.getNextReviewDate() != null && schedule.getNextReviewDate().isBefore(today));
        if (question != null) {
            vo.setType(question.getType());
            vo.setContent(question.getContent());
            vo.setOptions(question.getOptions());
            vo.setDifficulty(question.getDifficulty());
            vo.setAnswer(question.getAnswer());
            vo.setAnalysis(question.getAnalysis());
        }
        return vo;
    }
}