package com.kaoyan.platform.mcp;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MCP（Model Context Protocol）只读服务配置。
 *
 * <p>默认关闭：MCP 会把学情数据暴露给外部 AI 客户端，
 * 属于产品能力扩展，必须在明确开启并确认鉴权后才对外。
 */
@Data
@ConfigurationProperties(prefix = "app.mcp")
public class McpProperties {

    private boolean enabled = false;

    /** 单用户每分钟调用上限；0 表示不限制 */
    private int rateLimitPerMinute = 30;

    private String serverName = "kaoyan-math-platform";

    private String serverVersion = "1.0.0";

    /** 复习计划单次最多返回多少条 */
    private int reviewPlanLimit = 20;
}
