package com.kaoyan.platform.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaoyan.platform.common.support.CurrentUser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * MCP 只读端点（JSON-RPC 2.0 最小子集）。
 *
 * <p>为什么路径是 /api/mcp 而不是 /mcp：生产 nginx 只把 /api/ 反代到后端，
 * 挂在 /mcp 上的端点公网根本访问不到，本地能跑、上线就 404。
 *
 * <p>为什么不做 SSE 传输：MCP 的 SSE 传输要维护长连接与 session id，
 * 对"查一次学情"这种一问一答场景是过度设计；单次 POST 已经够用，
 * 真要接 SSE 也只是在这一层加壳，工具实现不用动。
 *
 * <p>鉴权完全复用现有 JWT 过滤器：SecurityConfig 的 anyRequest().authenticated()
 * 已经覆盖 /api/mcp，token_version 校验、改密即失效这些都不用重写。
 * 这里只从 CurrentUser 取 userId，绝不读请求体里的任何用户字段。
 *
 * <p>开关关闭时整个 Controller 不注册，端点表现为 404（已登录）或 401（未登录），
 * 与改造前完全一致。
 */
@RestController
@RequestMapping("/api/mcp")
@ConditionalOnProperty(name = "app.mcp.enabled", havingValue = "true")
public class McpController {

    private static final Logger log = LoggerFactory.getLogger(McpController.class);
    private static final String JSON_RPC_VERSION = "2.0";
    private static final String PROTOCOL_VERSION = "2024-11-05";

    private final McpQueryService queryService;
    private final McpRateLimiter rateLimiter;
    private final McpProperties properties;
    private final CurrentUser currentUser;
    private final ObjectMapper objectMapper;

    public McpController(McpQueryService queryService, McpRateLimiter rateLimiter,
                         McpProperties properties, CurrentUser currentUser,
                         ObjectMapper objectMapper) {
        this.queryService = queryService;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.currentUser = currentUser;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> handle(@RequestBody(required = false) JsonNode request) {
        Long userId = currentUser.getUserId();
        if (request == null || !request.isObject()) {
            return ResponseEntity.ok(error(null, -32600, "Invalid Request"));
        }
        if (!rateLimiter.allow(userId)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(error(request.get("id"), -32000, "调用过于频繁，请稍后再试"));
        }

        JsonNode id = request.get("id");
        String method = request.path("method").asText("");
        JsonNode params = request.path("params");
        return switch (method) {
            case "initialize" -> ResponseEntity.ok(ok(id, initializeResult()));
            case "ping" -> ResponseEntity.ok(ok(id, Map.of()));
            case "tools/list" -> ResponseEntity.ok(ok(id, Map.of("tools", toolDefinitions())));
            case "tools/call" -> handleToolCall(id, params, userId);
            default -> ResponseEntity.ok(error(id, -32601, "Method not found: " + method));
        };
    }

    private Map<String, Object> initializeResult() {
        Map<String, Object> serverInfo = new LinkedHashMap<>();
        serverInfo.put("name", properties.getServerName());
        serverInfo.put("version", properties.getServerVersion());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", PROTOCOL_VERSION);
        result.put("capabilities", Map.of("tools", Map.of()));
        result.put("serverInfo", serverInfo);
        return result;
    }

    private ResponseEntity<Map<String, Object>> handleToolCall(JsonNode id, JsonNode params,
                                                               Long userId) {
        String name = params.path("name").asText("");
        JsonNode args = params.path("arguments");
        Map<String, Object> payload;
        try {
            payload = switch (name) {
                case "query_my_mastery" -> queryService.mastery(
                        userId, args.path("period").asText("7d"));
                case "query_review_plan" -> queryService.reviewPlan(
                        userId, args.path("limit").asInt(properties.getReviewPlanLimit()));
                default -> null;
            };
        } catch (Exception e) {
            // 工具异常必须回成 JSON-RPC 正常响应 + isError，否则调用方会当成协议错误重试
            log.warn("MCP 工具执行失败：tool={}, user={}, error={}", name, userId, e.getMessage());
            return ResponseEntity.ok(ok(id, toolError("查询失败，请稍后重试")));
        }
        if (payload == null) {
            return ResponseEntity.ok(error(id, -32602, "未知工具: " + name));
        }
        try {
            return ResponseEntity.ok(ok(id, toolResult(objectMapper.writeValueAsString(payload))));
        } catch (Exception e) {
            return ResponseEntity.ok(ok(id, toolError("结果序列化失败")));
        }
    }

    private Map<String, Object> toolResult(String text) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("type", "text");
        content.put("text", text);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", List.of(content));
        result.put("isError", false);
        return result;
    }

    private Map<String, Object> toolError(String message) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("type", "text");
        content.put("text", message);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", List.of(content));
        result.put("isError", true);
        return result;
    }

    /**
     * 工具清单：只有两个只读查询。
     * 不提供 search_question / 任何写操作——前者和向量召回重复，
     * 后者在只读服务里不该出现。
     */
    private List<Map<String, Object>> toolDefinitions() {
        Map<String, Object> masterySchema = new LinkedHashMap<>();
        masterySchema.put("type", "object");
        Map<String, Object> period = new LinkedHashMap<>();
        period.put("type", "string");
        period.put("enum", List.of("7d", "30d"));
        period.put("default", "7d");
        period.put("description", "统计时间范围：最近 7 天或 30 天");
        masterySchema.put("properties", Map.of("period", period));
        masterySchema.put("required", List.of());

        Map<String, Object> reviewSchema = new LinkedHashMap<>();
        reviewSchema.put("type", "object");
        Map<String, Object> limit = new LinkedHashMap<>();
        limit.put("type", "integer");
        limit.put("minimum", 1);
        // 与实现里的截断上限保持一致，避免 schema 承诺 50 实际只给 20
        limit.put("maximum", properties.getReviewPlanLimit());
        limit.put("default", properties.getReviewPlanLimit());
        reviewSchema.put("properties", Map.of("limit", limit));
        reviewSchema.put("required", List.of());

        List<Map<String, Object>> tools = new ArrayList<>();
        tools.add(tool("query_my_mastery",
                "查询当前用户最近一段时间的练习正确率、错题数与最弱知识点，"
                        + "用于回答『我哪块最弱』『最近练得怎么样』", masterySchema));
        tools.add(tool("query_review_plan",
                "查询当前用户今天到期需要复习的题目清单，按到期日升序", reviewSchema));
        return tools;
    }

    private Map<String, Object> tool(String name, String description,
                                     Map<String, Object> schema) {
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("name", name);
        tool.put("description", description);
        tool.put("inputSchema", schema);
        return tool;
    }

    private Map<String, Object> ok(JsonNode id, Object result) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", JSON_RPC_VERSION);
        response.put("id", id == null ? null : objectMapper.convertValue(id, Object.class));
        response.put("result", result);
        return response;
    }

    private Map<String, Object> error(JsonNode id, int code, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", JSON_RPC_VERSION);
        response.put("id", id == null ? null : objectMapper.convertValue(id, Object.class));
        response.put("error", error);
        return response;
    }
}
