package com.kaoyan.platform.report.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaoyan.platform.report.vo.DailyReportVO;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 报告 Cache-Aside：读先查 Redis，未命中查库回填；练习提交后删缓存。
 * Redis 不可用时全部降级为查库，不影响主流程。
 */
@Service
public class ReportCacheService {

    private static final Logger log = LoggerFactory.getLogger(ReportCacheService.class);

    /**
     * 当天报告只用 60 秒短 TTL：evict 可能因 Redis 熔断被跳过，
     * 旧快照最多 60 秒就自愈，不会出现"当天新做的题一天都看不到"。
     */
    private static final long TODAY_TTL_SECONDS = 60;

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final long ttlSeconds;
    private final Clock clock;
    /** Redis 故障后短暂熔断，避免每个请求都等连接超时 */
    private volatile long unavailableUntil = 0L;

    @Autowired
    public ReportCacheService(StringRedisTemplate redis,
                              ObjectMapper objectMapper,
                              @Value("${app.cache.report.enabled:true}") boolean enabled,
                              @Value("${app.cache.report.ttl-seconds:90000}") long ttlSeconds,
                              Clock clock) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.ttlSeconds = ttlSeconds;
        this.clock = clock;
    }

    /** 单测入口：不注入 Clock 时按系统时区判断"今天" */
    ReportCacheService(StringRedisTemplate redis, ObjectMapper objectMapper,
                       boolean enabled, long ttlSeconds) {
        this(redis, objectMapper, enabled, ttlSeconds, Clock.systemDefaultZone());
    }

    public DailyReportVO get(Long userId, LocalDate date) {
        if (!enabled || System.currentTimeMillis() < unavailableUntil) {
            return null;
        }
        try {
            String json = redis.opsForValue().get(key(userId, date));
            return json == null ? null : objectMapper.readValue(json, DailyReportVO.class);
        } catch (Exception e) {
            markUnavailable(e);
            return null;
        }
    }

    public void put(Long userId, LocalDate date, DailyReportVO report) {
        if (!enabled || System.currentTimeMillis() < unavailableUntil) {
            return;
        }
        try {
            long ttl = date.equals(LocalDate.now(clock))
                    ? TODAY_TTL_SECONDS
                    // 历史日期加随机抖动，避免同一批 key 同时过期造成雪崩
                    : ttlSeconds + ThreadLocalRandom.current().nextLong(600);
            redis.opsForValue().set(key(userId, date),
                    objectMapper.writeValueAsString(report), Duration.ofSeconds(ttl));
        } catch (Exception e) {
            markUnavailable(e);
        }
    }

    public void evict(Long userId, LocalDate date) {
        if (!enabled || System.currentTimeMillis() < unavailableUntil) {
            return;
        }
        try {
            redis.delete(key(userId, date));
        } catch (Exception e) {
            markUnavailable(e);
        }
    }

    private void markUnavailable(Exception e) {
        unavailableUntil = System.currentTimeMillis() + 30_000L;
        log.warn("报告缓存不可用，30 秒内降级查库：{}", e.getMessage());
    }

    private String key(Long userId, LocalDate date) {
        return "report:" + userId + ":" + date;
    }
}
