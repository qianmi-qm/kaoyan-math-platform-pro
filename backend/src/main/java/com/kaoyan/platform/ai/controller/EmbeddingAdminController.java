package com.kaoyan.platform.ai.controller;

import com.kaoyan.platform.ai.embedding.EmbeddingIndexService;
import com.kaoyan.platform.ai.embedding.VectorIndexService;
import com.kaoyan.platform.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 向量索引运维端点。
 *
 * <p>重建是幂等的：题目内容没变就跳过，可以放心重复点。
 * 放在 /api/admin/** 下，由 SecurityConfig 统一要求 ADMIN 角色。
 */
@Tag(name = "AI 向量索引")
@RestController
@RequestMapping("/api/admin/ai/embeddings")
public class EmbeddingAdminController {

    private final EmbeddingIndexService embeddingIndexService;
    private final VectorIndexService vectorIndexService;

    public EmbeddingAdminController(EmbeddingIndexService embeddingIndexService,
                                    VectorIndexService vectorIndexService) {
        this.embeddingIndexService = embeddingIndexService;
        this.vectorIndexService = vectorIndexService;
    }

    @Operation(summary = "重建公共题向量索引：内容未变的题自动跳过")
    @PostMapping("/rebuild")
    public Result<EmbeddingIndexService.RebuildResult> rebuild() {
        return Result.ok(embeddingIndexService.rebuild());
    }

    @Operation(summary = "向量索引状态")
    @GetMapping
    public Result<Map<String, Object>> status() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("size", vectorIndexService.size());
        status.put("ready", vectorIndexService.ready());
        return Result.ok(status);
    }
}
