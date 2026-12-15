package com.kaoyan.platform.auth.service;

import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 登录/注册限流。优先用 Redis 计数器，多实例共享；Redis 不可用时降级到本地内存。
 * 登录：username+IP 5 次/5 分钟，IP 30 次/5 分钟；注册：IP 10 次/小时。
 * 邮件类操作：每用户 30 秒 1 次、每小时最多 5 次。
 *
 * 登录走"先 INCR 占位再判断超限"：先读再写会让并发请求同时读到 0 而全部放行；
 * 占位后认证成功再 DECR 退还，语义仍然是"失败才计数"。
 */
@Component
public class AuthRateLimiter {

    static final int LOGIN_MAX_FAILURES = 5;
    static final Duration LOGIN_WINDOW = Duration.ofMinutes(5);
    static final int LOGIN_IP_MAX_FAILURES = 30;
    // 校园网/宿舍 NAT 下几十个学生共用一个出口 IP，10 次/小时会误伤第 11 个注册的人；
    // 真实滥用由"每用户邮件 5 封/小时"兜住，这里放宽到 50。
    static final int REGISTER_MAX = 50;
    static final Duration REGISTER_WINDOW = Duration.ofHours(1);
    static final int FORGOT_MAX = 3;
    static final Duration FORGOT_WINDOW = Duration.ofMinutes(15);
    static final int EMAIL_MAX_PER_HOUR = 5;
    static final Duration EMAIL_HOUR_WINDOW = Duration.ofHours(1);
    static final Duration EMAIL_MIN_INTERVAL = Duration.ofSeconds(30);
    private static final long CLEANUP_EVERY = 256;
    private static final long REDIS_RETRY_MS = 30_000L;
    private static final int MAX_LOCAL_COUNTERS = 20_000;

    private final Clock clock;
    private final StringRedisTemplate redis;
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();
    private final AtomicLong operations = new AtomicLong();
    private volatile long redisDownUntil = 0L;

    public AuthRateLimiter(Clock clock) {
        this(clock, (StringRedisTemplate) null);
    }

    @Autowired
    public AuthRateLimiter(Clock clock, ObjectProvider<StringRedisTemplate> redisProvider) {
        this(clock, redisProvider.getIfAvailable());
    }

    private AuthRateLimiter(Clock clock, StringRedisTemplate redis) {
        this.clock = clock;
        this.redis = redis;
    }

    /**
     * 登录限流：用 INCR 占位后再判断，避免"先查再写"下并发请求全部放行。
     * 认证成功由 onLoginSuccess 把这次占位退还（DECR）；失败保留占位，相当于计一次失败。
     */
    public void checkLogin(String username, String ip) {
        String userKey = "login:" + username.toLowerCase() + ":" + ip;
        String ipKey = "login-ip:" + ip;
        String message = limitMessage(LOGIN_WINDOW);
        reserve(userKey, LOGIN_MAX_FAILURES, LOGIN_WINDOW, message);
        try {
            reserve(ipKey, LOGIN_IP_MAX_FAILURES, LOGIN_WINDOW, message);
        } catch (BusinessException e) {
            // 第二个维度被拦：回退第一维的占位，避免用户维度计数被越顶越高
            release(userKey);
            throw e;
        }
    }

    /**
     * 失败计数。生产路径上失败已由 checkLogin 的占位完成，这里保留给直接调用方，
     * 重复调用只会多计一次，不影响限流上限的判断。
     */
    public void onLoginFailure(String username, String ip) {
        increment("login:" + username.toLowerCase() + ":" + ip, LOGIN_WINDOW);
        increment("login-ip:" + ip, LOGIN_WINDOW);
    }

    /** 认证成功：退还 checkLogin 的占位，让成功登录不占用失败额度 */
    public void onLoginSuccess(String username, String ip) {
        release("login:" + username.toLowerCase() + ":" + ip);
        release("login-ip:" + ip);
    }

    /** 改邮箱 / 重发验证邮件：每用户 30 秒 1 次、每小时最多 5 次 */
    public void checkEmailSend(Long userId) {
        String burstKey = "email-send:" + userId + ":30s";
        String hourKey = "email-send:" + userId + ":1h";
        reserve(burstKey, 1, EMAIL_MIN_INTERVAL, "发送过于频繁，请 30 秒后再试");
        try {
            reserve(hourKey, EMAIL_MAX_PER_HOUR, EMAIL_HOUR_WINDOW,
                    "发送过于频繁，请稍后再试");
        } catch (BusinessException e) {
            release(burstKey);
            throw e;
        }
    }

    public void checkRegister(String ip) {
        check("register:" + ip, REGISTER_MAX, REGISTER_WINDOW);
    }

    public void onRegister(String ip) {
        increment("register:" + ip, REGISTER_WINDOW);
    }

    public void checkForgot(String email, String ip) {
        check("forgot:" + email.toLowerCase() + ":" + ip, FORGOT_MAX, FORGOT_WINDOW);
    }

    public void onForgot(String email, String ip) {
        increment("forgot:" + email.toLowerCase() + ":" + ip, FORGOT_WINDOW);
    }

    private void check(String key, int max, Duration window) {
        if (checkRedis(key, max, window)) {
            return;
        }
        checkLocal(key, max, window);
    }

    private void increment(String key, Duration window) {
        if (incrementRedis(key, window)) {
            return;
        }
        incrementLocal(key, window);
    }

    private boolean checkRedis(String key, int max, Duration window) {
        if (redis == null || System.currentTimeMillis() < redisDownUntil) {
            return false;
        }
        try {
            String raw = redis.opsForValue().get(key);
            int count = raw == null ? 0 : Integer.parseInt(raw);
            if (count >= max) {
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                        "请求过于频繁，请 " + window.toMinutes() + " 分钟后再试");
            }
            return true;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            markRedisDown();
            return false;
        }
    }

    private boolean incrementRedis(String key, Duration window) {
        if (redis == null || System.currentTimeMillis() < redisDownUntil) {
            return false;
        }
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1) {
                redis.expire(key, window);
            }
            return true;
        } catch (Exception e) {
            markRedisDown();
            return false;
        }
    }

    /**
     * 占位：先 INCR 再判断上限。超过上限时把这次占位回退再抛异常，
     * 计数只反映"通过校验的尝试"，不会被反复重试无限顶大。
     */
    private void reserve(String key, int max, Duration window, String message) {
        if (reserveRedis(key, max, window, message)) {
            return;
        }
        reserveLocal(key, max, window, message);
    }

    /** 退还一次占位（认证成功 / 第二个维度被拦时用） */
    private void release(String key) {
        if (releaseRedis(key)) {
            return;
        }
        releaseLocal(key);
    }

    private boolean reserveRedis(String key, int max, Duration window, String message) {
        if (redis == null || System.currentTimeMillis() < redisDownUntil) {
            return false;
        }
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                // 第一次 INCR 后必须立刻设过期，否则计数器永不过期
                redis.expire(key, window);
            }
            if (count != null && count > max) {
                redis.opsForValue().decrement(key);
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, message);
            }
            return true;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            markRedisDown();
            return false;
        }
    }

    private boolean releaseRedis(String key) {
        if (redis == null || System.currentTimeMillis() < redisDownUntil) {
            return false;
        }
        try {
            Long count = redis.opsForValue().decrement(key);
            if (count != null && count < 0) {
                // key 已过期时 DECR 会造出 -1，清掉避免长期负数
                redis.delete(key);
            }
            return true;
        } catch (Exception e) {
            markRedisDown();
            return false;
        }
    }

    private void reserveLocal(String key, int max, Duration window, String message) {
        cleanupIfNeeded();
        Counter counter = counters.computeIfAbsent(key, ignored -> new Counter(clock.instant()));
        synchronized (counter) {
            resetIfExpired(counter, window);
            counter.count++;
            if (counter.count > max) {
                counter.count--;
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, message);
            }
        }
    }

    private void releaseLocal(String key) {
        Counter counter = counters.get(key);
        if (counter == null) {
            return;
        }
        synchronized (counter) {
            if (counter.count > 0) {
                counter.count--;
            }
        }
    }

    private String limitMessage(Duration window) {
        return "请求过于频繁，请 " + window.toMinutes() + " 分钟后再试";
    }

    private void checkLocal(String key, int max, Duration window) {
        cleanupIfNeeded();
        Counter counter = counters.computeIfAbsent(key, ignored -> new Counter(clock.instant()));
        synchronized (counter) {
            resetIfExpired(counter, window);
            if (counter.count >= max) {
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                        "请求过于频繁，请 " + window.toMinutes() + " 分钟后再试");
            }
        }
    }

    private void incrementLocal(String key, Duration window) {
        cleanupIfNeeded();
        Counter counter = counters.computeIfAbsent(key, ignored -> new Counter(clock.instant()));
        synchronized (counter) {
            resetIfExpired(counter, window);
            counter.count++;
        }
    }

    private void cleanupIfNeeded() {
        if (operations.incrementAndGet() % CLEANUP_EVERY != 0) {
            return;
        }
        Instant now = clock.instant();
        counters.entrySet().removeIf(entry ->
                Duration.between(entry.getValue().start, now).compareTo(REGISTER_WINDOW) >= 0);
        if (counters.size() > MAX_LOCAL_COUNTERS) {
            counters.clear();
        }
    }

    private void resetIfExpired(Counter counter, Duration window) {
        Instant now = clock.instant();
        if (Duration.between(counter.start, now).compareTo(window) >= 0) {
            counter.start = now;
            counter.count = 0;
        }
    }

    private void markRedisDown() {
        redisDownUntil = System.currentTimeMillis() + REDIS_RETRY_MS;
    }

    private static final class Counter {
        private Instant start;
        private int count;

        private Counter(Instant start) {
            this.start = start;
        }
    }
}
