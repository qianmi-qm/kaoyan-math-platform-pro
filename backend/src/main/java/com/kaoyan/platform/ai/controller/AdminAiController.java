package com.kaoyan.platform.ai.controller;

import com.kaoyan.platform.ai.service.AiExplanationService;
import com.kaoyan.platform.ai.vo.PublicExplanationWarmupVO;
import com.kaoyan.platform.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 公共题讲解运维接口：/api/admin/** 已在 SecurityConfig 限制为 ADMIN。 */
@Tag(name = "AI 管理员")
@RestController
@RequestMapping("/api/admin/ai")
public class AdminAiController {

    private final AiExplanationService aiExplanationService;

    public AdminAiController(AiExplanationService aiExplanationService) {
        this.aiExplanationService = aiExplanationService;
    }

    @Operation(summary = "公共题讲解预热：顺序生成缺失的共享缓存，单次最多 50 题")
    @PostMapping("/warmup")
    public Result<PublicExplanationWarmupVO> warmup(
            @RequestParam(defaultValue = "20") int limit) {
        return Result.ok(aiExplanationService.warmup(limit));
    }
}
