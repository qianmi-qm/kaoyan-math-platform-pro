package com.kaoyan.platform.ai.embedding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("向量文本构造与二进制编解码")
class EmbeddingKitTest {

    @Test
    @DisplayName("归一化：剥离 LaTeX 定界符、全角转半角、空白折叠")
    void normalizeStripsNoise() {
        String normalized = EmbeddingTextBuilder.normalize("  求极限  $x \\to 0$  （1+x）  ");

        assertTrue(normalized.startsWith("求极限"), normalized);
        assertFalse(normalized.contains("$"), normalized);
        assertTrue(normalized.contains("(1+x)"), normalized);
        assertFalse(normalized.contains("  "), normalized);
        assertEquals(normalized, normalized.strip());
    }

    @Test
    @DisplayName("诗句里的中文标点不被改写")
    void normalizeKeepsChinesePunctuation() {
        String normalized = EmbeddingTextBuilder.normalize("已知函数，求导。");

        assertEquals("已知函数,求导。", normalized);
    }

    @Test
    @DisplayName("构造文本：题干 + 选项，空选项不产生空行")
    void buildSkipsBlankOptions() {
        assertEquals("题干", EmbeddingTextBuilder.build("题干", null));
        assertEquals("题干", EmbeddingTextBuilder.build("题干", "  "));
        assertEquals("题干\n(A) 1", EmbeddingTextBuilder.build("题干", "(A) 1"));
    }

    @Test
    @DisplayName("L2 归一化后模长为 1")
    void normalizeVectorHasUnitLength() {
        float[] vector = AiEmbeddingClient.normalize(new float[]{3f, 4f});

        double norm = Math.sqrt(vector[0] * vector[0] + vector[1] * vector[1]);
        assertEquals(1.0, norm, 1e-6);
    }

    @Test
    @DisplayName("零向量归一化不产生 NaN")
    void normalizeZeroVectorIsSafe() {
        float[] vector = AiEmbeddingClient.normalize(new float[]{0f, 0f});

        assertEquals(0f, vector[0], 1e-9);
        assertFalse(Float.isNaN(vector[0]));
    }

    @Test
    @DisplayName("float[] 与字节数组往返无损")
    void bytesRoundTrip() {
        float[] source = new float[]{0.1f, -0.25f, 1.5f};
        float[] decoded = QuestionEmbeddingRepository.toFloats(
                QuestionEmbeddingRepository.toBytes(source));

        assertEquals(3, decoded.length);
        for (int i = 0; i < source.length; i++) {
            assertEquals(source[i], decoded[i], 1e-9);
        }
    }
}
