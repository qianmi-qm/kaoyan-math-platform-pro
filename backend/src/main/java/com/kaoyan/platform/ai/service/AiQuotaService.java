package com.kaoyan.platform.ai.service;

import com.kaoyan.platform.ai.entity.AiUsage;
import com.kaoyan.platform.ai.mapper.AiBonusQuotaMapper;
import com.kaoyan.platform.ai.mapper.AiUsageMapper;
import com.kaoyan.platform.ai.vo.AiQuotaVO;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * AI 次数：每周 N 次免费 + 卡密兑换来的付费次数。
 * 只在真正调用模型时扣减；缓存讲解、降级解析、调用失败都不扣。
 *
 * 免费额度按"自然周"统计（周一 00:00 起）。实现上把**本周周一的日期**写进
 * ai_usage.usage_date，表结构不用改：查询键从"今天"换成"本周周一"，
 * 跨周自然归零，也避免滚动窗口那种"每用一次就往后推 7 天"的边界 bug。
 */
@Service
public class AiQuotaService {

    /** 扣减来源。退款必须退回原来的池子，否则免费次数会被"洗"成永久次数。 */
    public enum Pool { FREE, BONUS }

    private final AiUsageMapper usageMapper;
    private final AiBonusQuotaMapper bonusMapper;
    private final Clock clock;
    private final int weeklyQuota;

    public AiQuotaService(AiUsageMapper usageMapper, AiBonusQuotaMapper bonusMapper, Clock clock,
                          @Value("${app.ai.free-quota-per-week:10}") int weeklyQuota) {
        this.usageMapper = usageMapper;
        this.bonusMapper = bonusMapper;
        this.clock = clock;
        this.weeklyQuota = weeklyQuota;
    }

    /**
     * 占用一次额度：先扣本周免费，再扣付费次数。
     *
     * @return 扣的是哪个池子；两个都空了返回 null（调用方据此提示兑换）
     */
    public Pool tryConsume(Long userId) {
        LocalDate weekStart = weekStart();
        if (weeklyQuota > 0) {
            // 先补计数行，再条件自增：两步都不依赖 JDBC 驱动的 affected-rows 语义
            usageMapper.ensureRow(userId, weekStart);
            if (usageMapper.tryConsume(userId, weekStart, weeklyQuota) > 0) {
                return Pool.FREE;
            }
        }
        return bonusMapper.tryConsume(userId) > 0 ? Pool.BONUS : null;
    }

    public AiQuotaVO quota(Long userId) {
        LocalDate weekStart = weekStart();
        AiUsage usage = usageMapper.selectByUserAndDate(userId, weekStart);
        int used = usage == null || usage.getRequestCount() == null ? 0 : usage.getRequestCount();
        Integer bonus = bonusMapper.selectRemaining(userId);
        return new AiQuotaVO(weekStart, weeklyQuota, used, Math.max(0, weeklyQuota - used),
                bonus == null ? 0 : bonus);
    }

    public void addTokens(Long userId, int tokens) {
        if (tokens > 0) {
            usageMapper.addTokens(userId, weekStart(), tokens);
        }
    }

    /** 模型调用失败、没有产出结果时退款，退回当初扣的那个池子 */
    public void refund(Long userId, Pool pool) {
        if (pool == null) {
            return;
        }
        if (pool == Pool.FREE) {
            usageMapper.refund(userId, weekStart());
        } else {
            bonusMapper.refund(userId);
        }
    }

    public int getWeeklyQuota() {
        return weeklyQuota;
    }

    private LocalDate weekStart() {
        return LocalDate.now(clock).with(DayOfWeek.MONDAY);
    }
}
