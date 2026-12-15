package com.kaoyan.platform.mcp;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * MCP 单用户分钟级限流。
 *
 * <p>为什么单独做而不复用 AuthRateLimiter：那个是防撞库的登录限流，
 * 粒度是"用户名/IP + 动作"，语义不同。混用会让一次登录失败顺带影响 MCP 调用。
 *
 * <p>Redis 不可用时放行：MCP 是只读查询，限流是为了防刷，
 * 不该因为计数故障把整个能力停掉。
 */
@Component
public class McpRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(McpRateLimiter.class);
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    private final StringRedisTemplate redis;
    private final McpProperties properties;

    public McpRateLimiter(StringRedisTemplate redis, McpProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public boolean allow(Long userId) {
        int limit = properties.getRateLimitPerMinute();
        if (limit <= 0) {
            return true;
        }
        try {
            String key = "mcp:rate:" + userId + ":" + LocalDateTime.now().format(MINUTE);
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                // 留两分钟过期，避免跨分钟边界时 key 立刻消失导致计数丢失
                redis.expire(key, Duration.ofMinutes(2));
            }
            return count == null || count <= limit;
        } catch (Exception e) {
            log.warn("MCP 限流计数失败，放行本次请求: {}", e.getMessage());
            return true;
        }
    }
}
