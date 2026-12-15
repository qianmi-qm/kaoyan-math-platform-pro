package com.kaoyan.platform.review.domain;

import java.time.LocalDate;

/**
 * 间隔重复调度：DSR（Difficulty / Stability / Retrievability）模型。
 *
 * 与艾宾浩斯固定间隔的区别：每道题独立维护"难度"和"记忆稳定度"，
 * 复习间隔由稳定度和目标保留率反推，而不是所有题共用 1/2/4/7/15 天。
 * 同样复习成功一次，简单题的间隔会比难题拉得更长；临期才想起来
 * 说明这次回忆价值高，间隔涨幅也更大。
 *
 * 模型思想参考 Free Spaced Repetition Scheduler（FSRS）公开的论文与算法描述，
 * 公式系数按本项目场景自行拟定并独立实现，未复制任何开源项目的源代码。
 *
 * 纯函数、无 Spring 依赖，便于单测。
 *
 * <p>三个核心量（后面所有公式都围绕它们转）：
 * <ul>
 *   <li>D（Difficulty 难度，1~10）：这道题对"当前这个人"有多难。
 *       越难 → 复习成功时稳定度涨幅被压低、遗忘后回退越狠。它描述的是人题匹配度，
 *       不是题库里那栏给考生看的难度标签。</li>
 *   <li>S（Stability 稳定度，单位天）：记忆衰减到保留率 90% 所需的天数，
 *       也就是"这次记住之后能扛多久不复习"。S 越大代表记得越牢。</li>
 *   <li>R（Retrievability 可提取性，0~1）：此刻还能回忆起答案的概率。
 *       注意 R 不落库，而是每次用 S 和"距上次复习的天数 t"现算，
 *       所以同一道题隔一天看和隔十天看，R 完全不同。</li>
 * </ul>
 *
 * <p>调度闭环：答题结果 → 用当时的 R 更新 D 和 S → 用新的 S 反推
 * "保留率将降到 90% 的那一天"作为下次复习日。因为 S 是按题演进的，
 * 同样是答对一次，间隔可能是 2 天也可能是 60 天。
 *
 * <p>为什么全部写成 static、构造函数私有：
 * <ol>
 *   <li>输出只由入参决定，没有状态、没有 IO、不读时钟，脱离 Spring 容器
 *       就能在单测里毫秒级跑完边界值（S=0、R=1、D 越界、跨年间隔等）；</li>
 *   <li>如果做成 @Service 并注入时钟/当前用户，公式就不再可重放：
 *       同一输入两次调用可能不同结果，算法改错了也无法用固定用例回归；</li>
 *   <li>私有构造器阻止 new，明确"这是无状态工具类，不是实体"。</li>
 * </ol>
 */
public final class SpacedRepetitionScheduler {

    /** 难度取值区间：1 最容易，10 最难 */
    public static final double MIN_DIFFICULTY = 1.0;
    public static final double MAX_DIFFICULTY = 10.0;

    /** 新入队的初始状态 */
    public static final double INITIAL_DIFFICULTY = 5.0;
    public static final double INITIAL_STABILITY = 1.0;

    /** 目标保留率：排期时让记忆保留率降到该值时到期 */
    public static final double TARGET_RETENTION = 0.9;

    /** 单次间隔上限（天），防止稳定度累积导致异常大的日期 */
    public static final int MAX_INTERVAL_DAYS = 365;

    /** 毕业阈值（天）：间隔达到该值时退出复习队列，见 isGraduated */
    public static final int GRADUATION_INTERVAL_DAYS = 180;

    // 遗忘曲线常量：保证 elapsed == stability 时保留率恰为 0.9
    private static final double DECAY = -0.5;
    private static final double FACTOR = 19.0 / 81.0;

    private SpacedRepetitionScheduler() {
    }

    /**
     * 记忆保留率 R = (1 + FACTOR * t / S) ^ DECAY。
     * t=0 视为刚复习完，保留率 1.0；t=S 时恰好 0.9。
     *
     * 为什么用幂函数（负指数）而不是常见的 e^(-t/S)：
     * 指数衰减在 t=0 处斜率最大，意味着"刚背完就开始猛掉"，与实测不符；
     * 这里 DECAY 取负的幂函数在 t=0 处导数为 0，前期平稳、越往后掉得越快，
     * 更像"短期巩固好、长期才明显遗忘"的真实曲线。
     *
     * 负数按 0 处理是防御性设计：时区/客户端时间偏差可能让 lastReviewDate
     * 落在"未来"，若不夹紧会算出 R > 1，接着下一步难度更新就会出现负增量。
     *
     * @param stability   记忆稳定度（天），必须 > 0
     * @param elapsedDays 距上次复习的天数，负数按 0 处理
     */
    public static double retrievability(double stability, long elapsedDays) {
        if (stability <= 0) {
            throw new IllegalArgumentException("stability 必须为正：" + stability);
        }
        long elapsed = Math.max(0, elapsedDays);
        return Math.pow(1 + FACTOR * elapsed / stability, DECAY);
    }

    /**
     * 由稳定度反推间隔天数：让保留率降到 targetRetention 那天到期。
     * 目标保留率 0.9 时间隔约等于稳定度本身。
     *
     * 推导过程（把 retrievability 的公式反解出 t）：
     *   R = (1 + F * t / S) ^ DECAY
     *   t = S * (R ^ (1 / DECAY) - 1) / F
     * 代入 DECAY = -0.5、FACTOR = 19/81 且 R = 0.9：
     *   0.9^(-2) = 1/0.81 = 100/81，减 1 得 19/81，恰好等于 FACTOR，
     * 于是 t == S 是精确相等，而不是"约等于"。
     *
     * 也就是说 DECAY 与 FACTOR 是一对配套常量：FACTOR 专门被凑成 19/81，
     * 就是为了让"R(S)=0.9"和"interval(0.9)=S"同时成立。
     * 只改其中一个会破坏这条恒等式，所有历史间隔口径都会整体漂移。
     *
     * 结尾的 Math.round + clamp 各有原因：
     * - round：结果要落 DATE 列，保留小数会产生"今天到期还是明天到期"的歧义；
     * - 下限 1 天：S 极小时可能算出 0 或负数，会让同一道题当天无限重复出现；
     * - 上限 365 天：S 是连乘增长的，真实数据里可能溢出成几年后的日期。
     *
     * @param targetRetention 取值 (0, 1)
     */
    public static int intervalDays(double stability, double targetRetention) {
        requireStability(stability);
        if (targetRetention <= 0 || targetRetention > 1) {
            throw new IllegalArgumentException("targetRetention 必须在 (0,1]：" + targetRetention);
        }
        double days = stability * (Math.pow(targetRetention, 1 / DECAY) - 1) / FACTOR;
        return clampInterval((int) Math.round(days));
    }

    /** 默认目标保留率 0.9 下的间隔天数 */
    public static int intervalDays(double stability) {
        return intervalDays(stability, TARGET_RETENTION);
    }

    /**
     * 毕业阈值（天）：按目标保留率反推的间隔达到 180 天，视为已形成长期记忆，退出复习队列。
     *
     * 为什么用"间隔天数"而不是直接比较稳定度：稳定度和间隔在默认保留率下是 1:1 的
     * （intervalDays(S) 恰等于 S），但把阈值写在"天"上更贴近用户能感知的东西
     * ——"半年后才需要再看一次"，比"稳定度 180"好解释。
     *
     * 为什么阈值取 180 而不是沿用旧的"满 5 轮"：
     * 旧规则的轮次是固定的，一道题无论记得多牢都要走完 5 次；DSR 的意义就在于
     * 让间隔跟着记忆强度走，如果毕业条件还看轮次，就等于给模型套了个天花板。
     * 180 天意味着一次复习后能扛半年，考研周期内已经不需要主动复习了。
     */
    public static boolean isGraduated(double stability) {
        requireStability(stability);
        return intervalDays(stability) >= GRADUATION_INTERVAL_DAYS;
    }

    /**
     * 难度更新。
     * - 忘了：难度上调 1.2（封顶 10）
     * - 记住：按当时的保留率下调，回忆得越轻松（R 越接近 1）降得越多
     *
     * 这里的 retention 必须是"本次复习之前"算出的 R，不能是更新后的。
     * 调用方顺序固定为：先 retrievability(...) 求 R，再调本方法。
     * 若反过来先更新 S 再算 R，等于用未来的稳定度评价过去那一段记忆，
     * 涨幅会被系统性低估，而且同一份数据重算两次结果不同、不可复现。
     *
     * 记住时的下调量 0.4 * R 是连续量而不是"记住就固定降 0.5"：
     * R 高说明这道题已经很轻松，难度可以放心降；R 低说明是硬啃下来的，
     * 难度几乎不动。用连续值可以避免"碰巧蒙对一次"导致难度大幅跳变。
     */
    public static double nextDifficulty(double difficulty, double retention, boolean remembered) {
        requireDifficulty(difficulty);
        requireRetention(retention);
        if (remembered) {
            return clampDifficulty(difficulty - 0.4 * retention);
        }
        return clampDifficulty(difficulty + 1.2);
    }

    /**
     * 稳定度更新。
     * - 忘了：回退到 0.3S 左右，题目越难回退越狠（下限 1 天）
     * - 记住：按 (1-R) 与难度共同放大涨幅；R 越低说明这次回忆越吃力，
     *   间隔涨得越多，但难度高的题涨幅会被压低。
     *   稳定度较小时额外给一个线性起步（+1.5 天），避免早期每次都只涨 1 天。
     *
     * 记住时的涨幅 gain = 1 + 6 * (1-R) * (11-D) / 10，可以拆成三段看：
     * - 6 是最大涨幅基数；
     * - (1-R)：R 越低（越勉强才想起），说明这次成功回忆发生在"快要忘"的临界点，
     *   对记忆的巩固作用最大，所以间隔该涨得更多；R 接近 1（秒答）反而没多少增益。
     *   这是间隔重复模型的核心直觉，也是它比"固定 1/2/4/7/15 天"更贴合个体的原因；
     * - (11-D)/10 ∈ [0.1, 1]：难题即使勉强想起来了也不能把间隔拉太长，否则下次必然忘。
     *
     * S < 4 时额外保证至少 +1.5 天：早期 S 很小，纯乘法涨幅可能只有零点几天
     * （如 1 * 1.02），取整后仍是 1 天，用户会连着好几天看到同一道题，体感像"没生效"。
     * 这条线性起步只影响最开始的几次复习，S 变大后自然失效。
     *
     * 忘记时 keepRatio = 0.3 * (2 - 归一化难度)，D=1 约 0.57S、D=10 约 0.3S：
     * 越难的题遗忘后回退越狠。但无论多狠都夹到 INITIAL_STABILITY（1 天）以上，
     * 保证明天还能再见到它，而不是退化成 0 让 nextReviewDate 算不出来。
     */
    public static double nextStability(double stability, double difficulty,
                                       double retention, boolean remembered) {
        requireStability(stability);
        requireDifficulty(difficulty);
        requireRetention(retention);
        if (remembered) {
            double gain = 1 + 6.0 * (1 - retention) * (11 - difficulty) / 10;
            double grown = stability * gain;
            if (stability < 4) {
                grown = Math.max(grown, stability + 1.5);
            }
            return Math.max(INITIAL_STABILITY, grown);
        }
        double keepRatio = 0.3 * (2 - (difficulty - MIN_DIFFICULTY) / (MAX_DIFFICULTY - MIN_DIFFICULTY));
        return Math.max(INITIAL_STABILITY, stability * keepRatio);
    }

    /**
     * 下次复习日：从"实际复习日"起算，与艾宾浩斯实现保持一致的顺延语义。
     *
     * 基准取 reviewedOn（用户真正点"记住了"的那天），而不是原计划的 due 日期：
     * 用户拖了 5 天才来复习，这 5 天不该计入下一轮间隔 —— 否则每拖一次，
     * 后续排期就永久错位一天，越拖越乱。代价是整体计划会往后漂，
     * 但这正是真实学习节奏，宁可漂也不要错位。
     */
    public static LocalDate nextReviewDate(double stability, LocalDate reviewedOn) {
        return reviewedOn.plusDays(intervalDays(stability));
    }

    /**
     * 首次入队（答错）：稳定度取初始值，次日复习。
     *
     * 返回值刻意是 answeredOn 本身（当天），不是 plusDays(1)：
     * selectDue 的过滤条件是 next_review_date &lt;= today，返回明天的话，
     * 用户答错当下的「今日复习」会是空的，等于延迟一天才反馈，体验上像丢了数据。
     * 副作用是同一题当天再答错会走 upsert 把日期重置为今天，这正是我们要的。
     */
    public static LocalDate firstReviewDate(LocalDate answeredOn) {
        // 答错当天就进入复习队列：用户能立刻在"今日复习"看到这道题，而不是等到明天
        return answeredOn;
    }

    /**
     * 老数据迁移：把艾宾浩斯当前 stage 对应的固定间隔当作初始稳定度。
     * 这样存量题目第一次走 DSR 时不会因为稳定度缺失而被拉成超长间隔。
     *
     * stage 会越界（成功复习后 stage 可以等于 INTERVALS.length，表示已完成），
     * 所以用 Math.min 夹到数组末尾取 15 天；stage 为负（异常历史数据）则退回初始值 1 天。
     * 这段映射只是"一次性初始化"，之后完全由 DSR 自己演进，不再回头看 stage。
     */
    public static double stabilityFromLegacyStage(int stage) {
        int[] legacy = EbbinghausScheduler.INTERVALS;
        if (stage < 0) {
            return INITIAL_STABILITY;
        }
        return legacy[Math.min(stage, legacy.length - 1)];
    }

    private static void requireStability(double stability) {
        if (stability <= 0) {
            throw new IllegalArgumentException("stability 必须为正：" + stability);
        }
    }

    private static void requireDifficulty(double difficulty) {
        if (difficulty < MIN_DIFFICULTY || difficulty > MAX_DIFFICULTY) {
            throw new IllegalArgumentException("difficulty 越界：" + difficulty);
        }
    }

    private static void requireRetention(double retention) {
        if (retention <= 0 || retention > 1) {
            throw new IllegalArgumentException("retention 必须在 (0,1]：" + retention);
        }
    }

    private static double clampDifficulty(double difficulty) {
        return Math.max(MIN_DIFFICULTY, Math.min(MAX_DIFFICULTY, difficulty));
    }

    private static int clampInterval(int days) {
        return Math.max(1, Math.min(MAX_INTERVAL_DAYS, days));
    }
}
