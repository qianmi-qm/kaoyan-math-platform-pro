package com.kaoyan.platform.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaoyan.platform.common.support.CurrentUser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
@DisplayName("MCP 协议与鉴权边界")
class McpControllerTest {

    @Mock
    private McpQueryService queryService;
    @Mock
    private McpRateLimiter rateLimiter;
    @Mock
    private CurrentUser currentUser;

    private McpController controller;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        controller = new McpController(queryService, rateLimiter, new McpProperties(),
                currentUser, objectMapper);
        Mockito.lenient().when(currentUser.getUserId()).thenReturn(1L);
        Mockito.lenient().when(rateLimiter.allow(anyLong())).thenReturn(true);
    }

    private JsonNode body(String raw) throws Exception {
        return objectMapper.readTree(raw);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> responseBody(ResponseEntity<Map<String, Object>> response) {
        return response.getBody();
    }

    @Test
    @DisplayName("initialize：返回协议版本与服务器信息")
    void initializeReturnsProtocolVersion() throws Exception {
        Map<String, Object> body = responseBody(controller.handle(
                body("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}")));

        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) body.get("result");
        assertEquals("2024-11-05", result.get("protocolVersion"));
        assertTrue(result.containsKey("capabilities"));
    }

    @Test
    @DisplayName("tools/list：只暴露两个只读工具，没有任何写操作")
    void toolsListContainsOnlyReadOnlyTools() throws Exception {
        Map<String, Object> body = responseBody(controller.handle(
                body("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}")));

        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) body.get("result");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> tools = (List<Map<String, Object>>) result.get("tools");
        assertEquals(2, tools.size());
        List<String> allowed = List.of("query_my_mastery", "query_review_plan");
        assertTrue(tools.stream().allMatch(tool -> allowed.contains(tool.get("name"))));
    }

    @Test
    @DisplayName("未知方法：返回 -32601，不执行任何查询")
    void unknownMethodReturnsProtocolError() throws Exception {
        Map<String, Object> body = responseBody(controller.handle(
                body("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"delete_everything\"}")));

        @SuppressWarnings("unchecked")
        Map<String, Object> error = (Map<String, Object>) body.get("error");
        assertEquals(-32601, error.get("code"));
        verify(queryService, never()).mastery(anyLong(), Mockito.anyString());
    }

    @Test
    @DisplayName("限流超限：返回 429")
    void rateLimitedReturns429() throws Exception {
        when(rateLimiter.allow(1L)).thenReturn(false);

        ResponseEntity<Map<String, Object>> response = controller.handle(
                body("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/list\"}"));

        assertEquals(429, response.getStatusCode().value());
    }

    @Test
    @DisplayName("参数里塞 userId 不生效：查询只使用服务端上下文里的用户")
    void userIdFromArgumentsIsIgnored() throws Exception {
        when(queryService.mastery(1L, "7d")).thenReturn(Map.of("gradedCount", 0));

        controller.handle(body("""
                {"jsonrpc":"2.0","id":5,"method":"tools/call",
                 "params":{"name":"query_my_mastery",
                           "arguments":{"period":"7d","userId":999}}}
                """));

        verify(queryService).mastery(1L, "7d");
        verify(queryService, never()).mastery(999L, "7d");
    }

    @Test
    @DisplayName("未知工具：返回 -32602")
    void unknownToolReturnsInvalidParams() throws Exception {
        Map<String, Object> body = responseBody(controller.handle(body("""
                {"jsonrpc":"2.0","id":6,"method":"tools/call",
                 "params":{"name":"drop_table","arguments":{}}}
                """)));

        @SuppressWarnings("unchecked")
        Map<String, Object> error = (Map<String, Object>) body.get("error");
        assertEquals(-32602, error.get("code"));
    }
}
