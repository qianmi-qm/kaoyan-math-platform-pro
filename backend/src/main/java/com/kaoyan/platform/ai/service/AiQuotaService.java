package com.kaoyan.platform.ai.service;

import com.kaoyan.platform.ai.entity.AiUsage;
import com.kaoyan.platform.ai.mapper.AiBonusQuotaMapper;
import com.kaoyan.platform.ai.mapper.AiUsageMapper;
import com.kaoyan.platform.ai.vo.AiQuotaVO;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * AI 次数：每周 N 次免费 + 兑换码（卡密）增加的扩展次数。
 * 只在真正调用模型时扣减；缓存讲解、降级解析、调用失败都不扣。
 *
 * 免费额度按"自然周"统计（周一 00:00 起）。实现上把**本周周一的日期**写进
 * ai_usage.usage_date，表结构不用改：查询键从"今天"换成"本周周一"，
 * 跨周自然归零，也避免滚动窗口那种"每用一次就往后推 7 天"的边界 bug。
 *
 * 另外有一层全站日上限（Redis 计数），防止单个账号或多个账号被脚本刷爆 API 账单。
 */
@Slf4j
@Service
public class AiQuotaService {

    /** 原子比较归属 token 并删锁：防止业务超时锁过期后误删其他请求新获取的锁 */
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    /** 扣减来源。退款必须退回原来的池子，否则免费次数会被"洗"成永久次数；GLOBAL_ONLY 表示公共题首次生成只占全站预算、不扣个人池。 */
    public enum Pool { FREE, BONUS, GLOBAL_ONLY }

    /**
     * 扣减凭证：记录扣的是哪个池子、扣款当周周一以及扣款当日日期。
     * 退款必须按凭证回退，不能重新算周/日——否则跨周或跨日退款会退错桶。
     */
    public record QuotaTicket(Pool pool, LocalDate weekStart, LocalDate usageDate) {
        public QuotaTicket(Pool pool, LocalDate weekStart) {
            this(pool, weekStart, weekStart);
        }
    }

    private final AiUsageMapper usageMapper;
    private final AiBonusQuotaMapper bonusMapper;
    private final StringRedisTemplate redis;
    private final Clock clock;
    private final int weeklyQuota;
    private final int globalDailyLimit;
    private final int photoDailyLimit;

    public AiQuotaService(AiUsageMapper usageMapper, AiBonusQuotaMapper bonusMapper,
                          StringRedisTemplate redis, Clock clock,
                          @Value("${app.ai.free-quota-per-week:10}") int weeklyQuota,
                          @Value("${app.ai.global-daily-limit:300}") int globalDailyLimit,
                          @Value("${app.ai.photo-daily-limit:25}") int photoDailyLimit) {
        this.usageMapper = usageMapper;
        this.bonusMapper = bonusMapper;
        this.redis = redis;
        this.clock = clock;
        this.weeklyQuota = weeklyQuota;
        this.globalDailyLimit = globalDailyLimit;
        this.photoDailyLimit = photoDailyLimit;
    }

    /**
     * 占用一次额度：先扣本周免费，再扣兑换码扩展次数。
     *
     * @return 扣减凭证（池子 + 扣款当周）；两个池都空了返回 null（调用方据此提示兑换）
     */
    public QuotaTicket tryConsume(Long userId) {
        checkGlobalBudget();
        LocalDate today = LocalDate.now(clock);
        LocalDate weekStart = weekStart();
        if (weeklyQuota > 0) {
            // 先补计数行，再条件自增：两步都不依赖 JDBC 驱动的 affected-rows 语义
            usageMapper.ensureRow(userId, weekStart);
            if (usageMapper.tryConsume(userId, weekStart, weeklyQuota) > 0) {
                countGlobal();
                return new QuotaTicket(Pool.FREE, weekStart, today);
            }
        }
        if (bonusMapper.tryConsume(userId) > 0) {
            countGlobal();
            return new QuotaTicket(Pool.BONUS, weekStart, today);
        }
        return null;
    }

    /**
     * 公共题首次在线生成：只校验并占用全站每日兜底预算，不扣用户个人免费池或扩展池。
     * 保证公共题讲解对用户免费，同时保留全站每日硬顶防止未预热新题被刷爆账单。
     */
    public QuotaTicket tryConsumeGlobalOnly() {
        checkGlobalBudget();
        LocalDate today = LocalDate.now(clock);
        countGlobal();
        return new QuotaTicket(Pool.GLOBAL_ONLY, weekStart(), today);
    }

    /**
     * 拍照识图：按自然日独立计数，不占每周讲解配额。
     *
     * 视觉模型免费，真正的约束是带宽、CPU 与全站兜底，所以这里只做防滥用闸门：
     * 计数走 Redis（与全站日上限同源），Redis 不可用时放行，不为计数故障停掉识图。
     *
     * @return false 表示今日识图次数已用完
     */
    public boolean tryConsumePhoto(Long userId) {
        checkGlobalBudget();
        if (photoDailyLimit > 0) {
            try {
                String key = photoKey(userId);
                Long count = redis.opsForValue().increment(key);
                if (count != null) {
                    if (count == 1L) {
                        redis.expire(key, Duration.ofDays(2));
                    }
                    if (count > photoDailyLimit) {
                        // 超限不占坑，否则本轮请求会把计数越推越高
                        redis.opsForValue().decrement(key);
                        return false;
                    }
                }
            } catch (Exception e) {
                log.warn("拍照识图计数失败，放行本次请求: {}", e.getMessage());
            }
        }
        countGlobal();
        return true;
    }

    /** 识图失败退款，必须与 tryConsumePhoto 成对使用 */
    public void refundPhoto(Long userId) {
        try {
            String key = photoKey(userId);
            Long count = redis.opsForValue().decrement(key);
            if (count != null && count <= 0) {
                redis.delete(key);
            }
        } catch (Exception e) {
            log.warn("回退拍照识图次数失败: {}", e.getMessage());
        }
        releaseGlobal();
    }

    /** 今日已用识图次数，供前端展示 */
    public int photoUsed(Long userId) {
        try {
            String value = redis.opsForValue().get(photoKey(userId));
            return value == null ? 0 : Integer.parseInt(value);
        } catch (Exception e) {
            return 0;
        }
    }

    public AiQuotaVO quota(Long userId) {
        LocalDate weekStart = weekStart();
        AiUsage usage = usageMapper.selectByUserAndDate(userId, weekStart);
        int used = usage == null || usage.getRequestCount() == null ? 0 : usage.getRequestCount();
        Integer bonus = bonusMapper.selectRemaining(userId);
        int photoUsed = photoUsed(userId);
        return new AiQuotaVO(weekStart, weeklyQuota, used, Math.max(0, weeklyQuota - used),
                bonus == null ? 0 : bonus,
                photoDailyLimit, photoUsed, Math.max(0, photoDailyLimit - photoUsed));
    }

    public void addTokens(Long userId, int tokens) {
        addTokens(userId, weekStart(), tokens);
    }

    public void addTokens(Long userId, LocalDate weekStart, int tokens) {
        if (tokens > 0) {
            usageMapper.addTokens(userId, weekStart, tokens);
        }
    }

    /** 模型调用失败、没有产出结果时退款：按凭证退回原池子、扣款当周与扣款当日全站计数 */
    public void refund(Long userId, QuotaTicket ticket) {
        if (ticket == null) {
            return;
        }
        if (ticket.pool() == Pool.FREE) {
            int affected = usageMapper.refund(userId, ticket.weekStart());
            if (affected == 0) {
                // 扣款当周的计数行已不存在，退款无处可落。不静默吞掉：至少留痕，
                // 便于事后核对是否真有用户少了一次额度。
                log.warn("免费额度退款未命中计数行：user={}, weekStart={}",
                        userId, ticket.weekStart());
            }
        } else if (ticket.pool() == Pool.BONUS) {
            bonusMapper.refund(userId);
        }
        releaseGlobal(ticket.usageDate());
    }

    /**
     * 同用户同题的讲解去重锁：挡住双击、网络重试、多标签页导致的重复扣减额度。
     * value 存每次请求唯一的 UUID token，释放时通过 Lua 脚本比对归属后再删，防止超时误删他人锁。
     *
     * @return 非 null 表示放行（UUID 表示实际持锁，空串表示 Redis 故障降级放行）；null 表示正在生成中
     */
    public String tryAcquireExplainLock(Long userId, Long recordId) {
        String token = UUID.randomUUID().toString();
        try {
            Boolean acquired = redis.opsForValue().setIfAbsent(
                    explainLockKey(userId, recordId), token, Duration.ofMinutes(2));
            return Boolean.FALSE.equals(acquired) ? null : token;
        } catch (Exception e) {
            // Redis 不可用时放行：宁可偶尔多扣一次，也不能让讲解整体不可用
            log.warn("讲解去重锁获取失败，放行本次请求: {}", e.getMessage());
            return "";
        }
    }

    public void releaseExplainLock(Long userId, Long recordId, String token) {
        if (!StringUtils.hasText(token)) {
            return;
        }
        try {
            redis.execute(UNLOCK_SCRIPT, List.of(explainLockKey(userId, recordId)), token);
        } catch (Exception e) {
            log.warn("讲解去重锁释放失败: {}", e.getMessage());
        }
    }

    /**
     * 公共题的生成锁：共享讲解与用户无关，同一道题同一时刻只该有一个请求去调模型。
     * 拿不到锁返回 null，后到者应等待共享缓存出现，而不是各自扣减额度各生成一份。
     *
     * @return 非 null 表示放行（UUID 表示实际持锁，空串表示 Redis 故障降级放行）；null 表示别人正在生成
     */
    public String tryAcquirePublicExplainLock(Long questionId) {
        String token = UUID.randomUUID().toString();
        try {
            Boolean acquired = redis.opsForValue().setIfAbsent(
                    publicExplainLockKey(questionId), token, Duration.ofMinutes(2));
            return Boolean.FALSE.equals(acquired) ? null : token;
        } catch (Exception e) {
            log.warn("公共题讲解锁获取失败，放行本次请求: {}", e.getMessage());
            return "";
        }
    }

    public void releasePublicExplainLock(Long questionId, String token) {
        if (!StringUtils.hasText(token)) {
            return;
        }
        try {
            redis.execute(UNLOCK_SCRIPT, List.of(publicExplainLockKey(questionId)), token);
        } catch (Exception e) {
            log.warn("公共题讲解锁释放失败: {}", e.getMessage());
        }
    }

    private void checkGlobalBudget() {
        if (globalDailyLimit <= 0) {
            return;
        }
        try {
            String used = redis.opsForValue().get(globalKey());
            if (used != null && Integer.parseInt(used) >= globalDailyLimit) {
                throw new BusinessException(ErrorCode.GLOBAL_QUOTA_EXHAUSTED,
                        "今日全站 AI 次数已用完，请明天再试");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            // Redis 不可用时放行，避免因为计数故障停掉整个 AI 功能
            log.warn("读取全站 AI 用量失败，放行本次请求: {}", e.getMessage());
        }
    }

    private void countGlobal() {
        if (globalDailyLimit <= 0) {
            return;
        }
        try {
            String key = globalKey();
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, Duration.ofDays(2));
            }
        } catch (Exception e) {
            log.warn("写入全站 AI 用量失败: {}", e.getMessage());
        }
    }

    private void releaseGlobal() {
        releaseGlobal(LocalDate.now(clock));
    }

    private void releaseGlobal(LocalDate date) {
        if (globalDailyLimit <= 0) {
            return;
        }
        try {
            String key = globalKey(date);
            Long count = redis.opsForValue().decrement(key);
            if (count != null && count <= 0) {
                redis.delete(key);
            }
        } catch (Exception e) {
            log.warn("回退全站 AI 用量失败: {}", e.getMessage());
        }
    }

    private String globalKey() {
        return globalKey(LocalDate.now(clock));
    }

    private String globalKey(LocalDate date) {
        return "ai:global:" + date;
    }

    private String photoKey(Long userId) {
        return "ai:photo:" + userId + ":" + LocalDate.now(clock);
    }

    private String explainLockKey(Long userId, Long recordId) {
        return "ai:explain:" + userId + ":" + recordId;
    }

    private String publicExplainLockKey(Long questionId) {
        return "ai:explain:public:" + questionId;
    }

    private LocalDate weekStart() {
        return LocalDate.now(clock).with(DayOfWeek.MONDAY);
    }
}
