package com.kaoyan.platform.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.kaoyan.platform.ai.entity.AiUsage;
import com.kaoyan.platform.ai.mapper.AiBonusQuotaMapper;
import com.kaoyan.platform.ai.mapper.AiUsageMapper;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class AiQuotaServiceTest {

    @Mock
    private AiUsageMapper usageMapper;

    @Mock
    private AiBonusQuotaMapper bonusMapper;

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private AiQuotaService service;

    /** 2026-10-19 是周一，即本周周一本身：免费额度就记在这一天 */
    private final LocalDate weekStart = LocalDate.of(2026, 10, 19);

    private final String globalKey = "ai:global:2026-10-19";

    private final Clock clock = Clock.fixed(Instant.parse("2026-10-19T12:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        // 单测默认关掉全站日上限（0），避免每个用例都要 mock Redis
        service = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 0);
    }

    @Test
    @DisplayName("免费还有余额：扣免费池，不碰付费次数")
    void consumePrefersFree() {
        when(usageMapper.tryConsume(1L, weekStart, 10)).thenReturn(1);

        assertEquals(AiQuotaService.Pool.FREE, service.tryConsume(1L));
        verify(bonusMapper, never()).tryConsume(1L);
    }

    @Test
    @DisplayName("免费用完：自动扣卡密兑换的付费次数")
    void consumeFallsBackToBonus() {
        when(usageMapper.tryConsume(1L, weekStart, 10)).thenReturn(0);
        when(bonusMapper.tryConsume(1L)).thenReturn(1);

        assertEquals(AiQuotaService.Pool.BONUS, service.tryConsume(1L));
    }

    @Test
    @DisplayName("两个池子都空：返回 null，调用方提示兑换")
    void consumeReturnsNullWhenExhausted() {
        when(usageMapper.tryConsume(1L, weekStart, 10)).thenReturn(0);
        when(bonusMapper.tryConsume(1L)).thenReturn(0);

        assertNull(service.tryConsume(1L));
    }

    @Test
    @DisplayName("配额查询：本周已用、免费剩余、付费余额")
    void quotaReportsAllPools() {
        AiUsage usage = new AiUsage();
        usage.setRequestCount(7);
        when(usageMapper.selectByUserAndDate(1L, weekStart)).thenReturn(usage);
        when(bonusMapper.selectRemaining(1L)).thenReturn(30);

        var quota = service.quota(1L);
        assertEquals(weekStart, quota.getWeekStart());
        assertEquals(7, quota.getUsed());
        assertEquals(3, quota.getRemaining());
        assertEquals(30, quota.getBonusRemaining());

        service.addTokens(1L, 100);
        verify(usageMapper).addTokens(1L, weekStart, 100);
    }

    @Test
    @DisplayName("从没兑过卡密：付费余额行不存在，按 0 返回而不是 NPE")
    void quotaHandlesMissingBonusRow() {
        when(usageMapper.selectByUserAndDate(1L, weekStart)).thenReturn(null);
        when(bonusMapper.selectRemaining(1L)).thenReturn(null);

        var quota = service.quota(1L);
        assertEquals(10, quota.getRemaining());
        assertEquals(0, quota.getBonusRemaining());
    }

    @Test
    @DisplayName("退款必须回到原来的池子")
    void refundGoesBackToSamePool() {
        service.refund(1L, AiQuotaService.Pool.FREE);
        verify(usageMapper).refund(1L, weekStart);
        verify(bonusMapper, never()).refund(1L);

        service.refund(1L, AiQuotaService.Pool.BONUS);
        verify(bonusMapper).refund(1L);
    }

    @Test
    @DisplayName("周免费额度配成 0：直接走付费池，不建免费计数行")
    void zeroFreeQuotaSkipsUsageTable() {
        AiQuotaService noFree = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 0, 0);
        when(bonusMapper.tryConsume(1L)).thenReturn(1);

        assertEquals(AiQuotaService.Pool.BONUS, noFree.tryConsume(1L));
        verify(usageMapper, never()).ensureRow(1L, weekStart);
    }

    @Test
    @DisplayName("全站日上限已满：直接拒绝，不扣任何用户额度")
    void globalBudgetRejectsWhenReached() {
        AiQuotaService capped = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 5);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(globalKey)).thenReturn("5");

        BusinessException ex = assertThrows(BusinessException.class, () -> capped.tryConsume(1L));

        assertEquals(ErrorCode.GLOBAL_QUOTA_EXHAUSTED, ex.getErrorCode());
        verify(usageMapper, never()).tryConsume(1L, weekStart, 10);
        verify(bonusMapper, never()).tryConsume(1L);
    }

    @Test
    @DisplayName("全站计数：成功扣一次后自增，首次写入设置过期")
    void globalBudgetCountsSuccess() {
        AiQuotaService capped = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 100);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(globalKey)).thenReturn("0");
        when(valueOps.increment(globalKey)).thenReturn(1L);
        when(usageMapper.tryConsume(1L, weekStart, 10)).thenReturn(1);

        assertEquals(AiQuotaService.Pool.FREE, capped.tryConsume(1L));
        verify(valueOps).increment(globalKey);
        verify(redis).expire(globalKey, Duration.ofDays(2));
    }
}
