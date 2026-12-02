package com.kaoyan.platform.ai.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("模型 JSON 修复")
class ModelJsonRepairTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("LaTeX 单反斜杠被补成双反斜杠后可解析")
    void repairsLatexBackslashes() throws Exception {
        String raw = "{\"content\":\"求极限 $\\lim_{x\\to 0}\\frac{\\sin x}{x}$ 的值\"}";

        JsonNode node = objectMapper.readTree(ModelJsonRepair.repair(raw));

        assertEquals("求极限 $\\lim_{x\\to 0}\\frac{\\sin x}{x}$ 的值", node.path("content").asText());
    }

    @Test
    @DisplayName("合法转义（换行、引号、双反斜杠）不被破坏")
    void keepsLegalEscapes() throws Exception {
        String raw = "{\"a\":\"line1\\nline2\",\"b\":\"quote\\\"end\",\"c\":\"already\\\\done\"}";

        JsonNode node = objectMapper.readTree(ModelJsonRepair.repair(raw));

        assertEquals("line1\nline2", node.path("a").asText());
        assertEquals("quote\"end", node.path("b").asText());
        assertEquals("already\\done", node.path("c").asText());
    }

    @Test
    @DisplayName("尾随逗号被移除")
    void removesTrailingComma() throws Exception {
        String raw = "{\"options\":[\"A\",\"B\",],\"answer\":\"B\",}";

        JsonNode node = objectMapper.readTree(ModelJsonRepair.repair(raw));

        assertEquals(2, node.path("options").size());
        assertEquals("B", node.path("answer").asText());
    }

    @Test
    @DisplayName("空输入返回空串，不抛异常")
    void handlesEmpty() {
        assertTrue(ModelJsonRepair.repair(null).isEmpty());
        assertTrue(ModelJsonRepair.repair("").isEmpty());
    }
}
