package com.kaoyan.platform.ai.embedding;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 相似题召回评估（手动执行，默认禁用）。
 *
 * <p>为什么默认 @Disabled：跑它需要三件事同时成立——
 * 配好 embedding key、已执行 POST /api/admin/ai/embeddings/rebuild、
 * 数据里有真实题目的对应关系。CI 环境三者都没有，打开只会制造噪声。
 *
 * <p>为什么必须有这个评估：换模型、调 min-score、改文本构造之后，
 * "看起来更相似了"是主观判断；Recall@5 和 MRR 才能说明是真提升还是错觉。
 *
 * <p>标注方式：similar-pairs.csv 每行 queryQuestionId,expectedQuestionId,note，
 * 由人工确认这两道题在语义上确实互为最相似。建议至少标 50 组再下结论。
 */
@Disabled("需要真实 embedding key 与已建索引，手动执行")
@SpringBootTest
@DisplayName("相似题召回评估（手动）")
class SimilarityEvalTest {

    private static final int TOP_K = 10;

    @Autowired
    private SimilarityService similarityService;

    @Test
    @DisplayName("Recall@5 / Recall@10 / MRR 与随机基线对比")
    void evaluateRecallAndMrr() throws IOException {
        List<long[]> pairs = loadPairs();
        assertTrue(pairs.size() >= 10, "评估集至少需要 10 组标注");

        int hit5 = 0;
        int hit10 = 0;
        double mrrSum = 0;
        int evaluated = 0;

        for (long[] pair : pairs) {
            long queryId = pair[0];
            long expectedId = pair[1];
            List<SimilarityHit> hits = similarityService.recallByQuestionId(queryId, TOP_K);
            if (hits.isEmpty()) {
                continue;
            }
            evaluated++;
            int rank = -1;
            for (int i = 0; i < hits.size(); i++) {
                if (hits.get(i).questionId() == expectedId) {
                    rank = i + 1;
                    break;
                }
            }
            if (rank > 0 && rank <= 5) {
                hit5++;
            }
            if (rank > 0 && rank <= 10) {
                hit10++;
                mrrSum += 1.0 / rank;
            }
        }

        double recall5 = evaluated == 0 ? 0 : (double) hit5 / evaluated;
        double recall10 = evaluated == 0 ? 0 : (double) hit10 / evaluated;
        double mrr = evaluated == 0 ? 0 : mrrSum / evaluated;

        String report = """
                # 相似题召回评估

                - 标注组数：%d
                - 实际评估：%d（索引缺失或向量服务未就绪的组被跳过）
                - Recall@5：%.4f
                - Recall@10：%.4f
                - MRR：%.4f
                - 索引规模：%d

                基线对比：原 selectRandomByKp 为"同知识点随机取题"，
                期望 Recall@5 ≈ topK / 同知识点题量，请在结论里写明实测值。
                """.formatted(pairs.size(), evaluated, recall5, recall10, mrr,
                similarityService.recallByQuestionId(pairs.get(0)[0], TOP_K).size());

        Path out = Path.of("target", "similar-eval-report.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report, StandardCharsets.UTF_8);
        assertTrue(evaluated > 0, "没有任何一组评估成功，检查开关与索引");
    }

    private List<long[]> loadPairs() throws IOException {
        List<long[]> pairs = new ArrayList<>();
        try (InputStream in = getClass().getClassLoader()
                .getResourceAsStream("eval/similar-pairs.csv")) {
            if (in == null) {
                return pairs;
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                boolean header = true;
                while ((line = reader.readLine()) != null) {
                    if (header) {
                        header = false;
                        continue;
                    }
                    String trimmed = line.trim();
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                        continue;
                    }
                    String[] parts = trimmed.split(",");
                    if (parts.length < 2) {
                        continue;
                    }
                    pairs.add(new long[]{Long.parseLong(parts[0].trim()),
                            Long.parseLong(parts[1].trim())});
                }
            }
        }
        return pairs;
    }
}
