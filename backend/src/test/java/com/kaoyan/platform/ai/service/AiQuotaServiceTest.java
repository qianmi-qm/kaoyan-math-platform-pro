package com.kaoyan.platform.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;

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
        service = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 0, 25);
    }

    @Test
    @DisplayName("免费还有余额：扣免费池，不碰扩展次数")
    void consumePrefersFree() {
        when(usageMapper.tryConsume(1L, weekStart, 10)).thenReturn(1);

        assertEquals(AiQuotaService.Pool.FREE, service.tryConsume(1L).pool());
        verify(bonusMapper, never()).tryConsume(1L);
    }

    @Test
    @DisplayName("免费用完：自动扣兑换码增加的扩展次数")
    void consumeFallsBackToBonus() {
        when(usageMapper.tryConsume(1L, weekStart, 10)).thenReturn(0);
        when(bonusMapper.tryConsume(1L)).thenReturn(1);

        assertEquals(AiQuotaService.Pool.BONUS, service.tryConsume(1L).pool());
    }

    @Test
    @DisplayName("两个池子都空：返回 null，调用方提示兑换")
    void consumeReturnsNullWhenExhausted() {
        when(usageMapper.tryConsume(1L, weekStart, 10)).thenReturn(0);
        when(bonusMapper.tryConsume(1L)).thenReturn(0);

        assertNull(service.tryConsume(1L));
    }

    @Test
    @DisplayName("配额查询：本周已用、免费剩余、扩展余额")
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
    @DisplayName("从没用过兑换码：扩展余额行不存在，按 0 返回而不是 NPE")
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
        service.refund(1L, new AiQuotaService.QuotaTicket(AiQuotaService.Pool.FREE, weekStart));
        verify(usageMapper).refund(1L, weekStart);
        verify(bonusMapper, never()).refund(1L);

        service.refund(1L, new AiQuotaService.QuotaTicket(AiQuotaService.Pool.BONUS, weekStart));
        verify(bonusMapper).refund(1L);
    }

    @Test
    @DisplayName("跨周退款：按凭证退到扣款当周，不退进新一周")
    void refundUsesTicketWeekNotCurrentWeek() {
        LocalDate lastWeek = weekStart.minusWeeks(1);

        service.refund(1L, new AiQuotaService.QuotaTicket(AiQuotaService.Pool.FREE, lastWeek));

        verify(usageMapper).refund(1L, lastWeek);
        verify(usageMapper, never()).refund(1L, weekStart);
    }

    @Test
    @DisplayName("退款未命中计数行：不抛异常，静默降级只留日志")
    void refundToleratesMissingRow() {
        when(usageMapper.refund(1L, weekStart)).thenReturn(0);

        service.refund(1L, new AiQuotaService.QuotaTicket(AiQuotaService.Pool.FREE, weekStart));

        verify(usageMapper).refund(1L, weekStart);
    }

    @Test
    @DisplayName("讲解去重锁：已被占用返回 null，获取成功返回 UUID，Redis 故障返回空串降级放行")
    void explainLockBehavior() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(eq("ai:explain:1:11"), anyString(), eq(Duration.ofMinutes(2))))
                .thenReturn(false);

        assertNull(service.tryAcquireExplainLock(1L, 11L));

        when(valueOps.setIfAbsent(eq("ai:explain:1:12"), anyString(), eq(Duration.ofMinutes(2))))
                .thenThrow(new RuntimeException("redis down"));

        assertEquals("", service.tryAcquireExplainLock(1L, 12L));

        when(valueOps.setIfAbsent(eq("ai:explain:1:13"), anyString(), eq(Duration.ofMinutes(2))))
                .thenReturn(true);

        String token = service.tryAcquireExplainLock(1L, 13L);
        assertNotNull(token);
        assertFalse(token.isBlank());
    }

    @Test
    @DisplayName("讲解去重锁释放：使用 Lua 校验归属 token 删锁，降级空 token 跳过")
    @SuppressWarnings("unchecked")
    void releaseExplainLockUsesLuaWithOwnerToken() {
        service.releaseExplainLock(1L, 11L, "tok-123");
        verify(redis).execute(any(DefaultRedisScript.class), eq(List.of("ai:explain:1:11")), eq("tok-123"));

        service.releaseExplainLock(1L, 12L, "");
        verify(redis, never()).execute(any(DefaultRedisScript.class), eq(List.of("ai:explain:1:12")), any());
    }

    @Test
    @DisplayName("跨日退款：全站日计数按扣款凭证的 usageDate 回退，不误减新一天")
    void refundCrossDayUsesTicketUsageDate() {
        AiQuotaService capped = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 100, 25);
        LocalDate yesterday = LocalDate.of(2026, 10, 18);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.decrement("ai:global:2026-10-18")).thenReturn(5L);

        capped.refund(1L, new AiQuotaService.QuotaTicket(
                AiQuotaService.Pool.FREE, weekStart.minusWeeks(1), yesterday));

        verify(valueOps).decrement("ai:global:2026-10-18");
        verify(valueOps, never()).decrement(globalKey);
    }

    @Test
    @DisplayName("周免费额度配成 0：直接走扩展池，不建免费计数行")
    void zeroFreeQuotaSkipsUsageTable() {
        AiQuotaService noFree = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 0, 0, 25);
        when(bonusMapper.tryConsume(1L)).thenReturn(1);

        assertEquals(AiQuotaService.Pool.BONUS, noFree.tryConsume(1L).pool());
        verify(usageMapper, never()).ensureRow(1L, weekStart);
    }

    @Test
    @DisplayName("全站日上限已满：直接拒绝，不扣任何用户额度")
    void globalBudgetRejectsWhenReached() {
        AiQuotaService capped = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 5, 25);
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
        AiQuotaService capped = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 100, 25);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(globalKey)).thenReturn("0");
        when(valueOps.increment(globalKey)).thenReturn(1L);
        when(usageMapper.tryConsume(1L, weekStart, 10)).thenReturn(1);

        assertEquals(AiQuotaService.Pool.FREE, capped.tryConsume(1L).pool());
        verify(valueOps).increment(globalKey);
        verify(redis).expire(globalKey, Duration.ofDays(2));
    }

    @Test
    @DisplayName("识图计数：超过每日上限拒绝，并把多占的计数退回去")
    void photoDailyLimitRejectsAndRollsBack() {
        AiQuotaService limited = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 0, 25);
        String photoKey = "ai:photo:1:2026-10-19";
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(photoKey)).thenReturn(26L);

        assertFalse(limited.tryConsumePhoto(1L));
        verify(valueOps).decrement(photoKey);
    }

    @Test
    @DisplayName("识图计数：首次写入设过期，且不碰每周讲解配额")
    void photoConsumeDoesNotTouchWeeklyQuota() {
        AiQuotaService limited = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 0, 25);
        String photoKey = "ai:photo:1:2026-10-19";
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(photoKey)).thenReturn(1L);

        assertTrue(limited.tryConsumePhoto(1L));
        verify(redis).expire(photoKey, Duration.ofDays(2));
        verify(usageMapper, never()).tryConsume(1L, weekStart, 10);
        verify(bonusMapper, never()).tryConsume(1L);
    }

    @Test
    @DisplayName("公共题首次生成：仅占用全站每日预算，不扣个人免费池/扩展池，退款也只退全站计数")
    void globalOnlyConsumesAndRefundsOnlyGlobalBudget() {
        AiQuotaService capped = new AiQuotaService(usageMapper, bonusMapper, redis, clock, 10, 100, 25);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(globalKey)).thenReturn("3");
        when(valueOps.increment(globalKey)).thenReturn(4L);
        when(valueOps.decrement(globalKey)).thenReturn(3L);

        AiQuotaService.QuotaTicket ticket = capped.tryConsumeGlobalOnly();

        assertEquals(AiQuotaService.Pool.GLOBAL_ONLY, ticket.pool());
        verify(valueOps).increment(globalKey);
        verify(usageMapper, never()).tryConsume(any(), any(), eq(10));
        verify(bonusMapper, never()).tryConsume(any());

        capped.refund(1L, ticket);

        verify(valueOps).decrement(globalKey);
        verify(usageMapper, never()).refund(any(), any());
        verify(bonusMapper, never()).refund(any());
    }
}
