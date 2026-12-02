package com.kaoyan.platform.ai.embedding;

import java.util.List;

/**
 * 相似题召回结果。
 *
 * @param questionId   命中的题目 id
 * @param score        综合分（0.85*余弦 + 0.15*知识点重合），已按降序排列
 * @param contentBrief 题干摘要，最多 80 字，用于前端列表展示
 * @param kpNames      该题的知识点名称
 */
public record SimilarityHit(Long questionId, double score, String contentBrief,
                            List<String> kpNames) {
}
