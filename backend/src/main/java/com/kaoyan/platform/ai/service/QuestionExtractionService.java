package com.kaoyan.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaoyan.platform.ai.config.AiProperties;
import com.kaoyan.platform.ai.support.ModelJsonRepair;
import com.kaoyan.platform.ai.support.ImageGuard;
import com.kaoyan.platform.ai.support.LatexNormalizer;
import com.kaoyan.platform.ai.vo.QuestionExtractResult;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.reactive.function.client.WebClientResponseException;

/**
 * 我的题库拍照识别：图片校验 → 扣识图次数 → GLM-4V-Flash 转写 → 结构化题目。
 *
 * <p>为什么不复用 PhotoSearchService：拍照搜题要「答案 + 解析步骤」并写搜题历史，
 * 题库录入只需要题干/选项/答案/难度，解析必须留空由用户自己填。两条路径混用提示词
 * 会把解析文字带进用户题库，所以这里单独一条链路，只共用视觉 provider 客户端。
 *
 * <p>识图次数走独立的每日计数（AiQuotaService.tryConsumePhoto，与拍照搜题的每周讲解配额隔离）：
 * 先抢本地并发信号量再扣 Redis 计数，避免并发满员被拒时多走一次 Redis 扣减与回退。
 */
@Service
public class QuestionExtractionService {

    private static final Logger log = LoggerFactory.getLogger(QuestionExtractionService.class);
    private static final int MAX_OPTIONS = 8;
    private static final int MAX_KNOWLEDGE_POINTS = 10;
    /** 视觉调用是同步阻塞的，和拍照搜题一样限制同时进行数量 */
    private static final int MAX_CONCURRENT_EXTRACTIONS = 4;

    private final AiProperties properties;
    private final AiChatClient aiChatClient;
    private final ObjectMapper objectMapper;
    private final AiQuotaService quotaService;
    private final Semaphore permits = new Semaphore(MAX_CONCURRENT_EXTRACTIONS);

    public QuestionExtractionService(AiProperties properties, AiChatClient aiChatClient,
                                     ObjectMapper objectMapper, AiQuotaService quotaService) {
        this.properties = properties;
        this.aiChatClient = aiChatClient;
        this.objectMapper = objectMapper;
        this.quotaService = quotaService;
    }

    public QuestionExtractResult extract(Long userId, MultipartFile file) {
        ImageGuard.ImagePayload image = ImageGuard.validate(file, properties.getVisionMaxImageMb());
        AiChatClient.VisionProvider provider = aiChatClient.visionProvider(properties);
        if (!properties.isVisionEnabled() || !provider.configured()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "拍照识别未配置视觉模型（请设置 ZHIPU_API_KEY 或 AI_VISION_API_KEY / AI_VISION_BASE_URL）");
        }
        // 先抢本地并发许可再扣 Redis 计数：最便宜、可逆的操作放前面，避免满员被拒时多做一次扣减和退款
        if (!permits.tryAcquire()) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                    "当前识别题目人数较多，请稍后再试");
        }
        try {
            if (!quotaService.tryConsumePhoto(userId)) {
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                        "今日识图次数已用完，明天再来");
            }
            try {
                JsonNode response = callVision(provider, image);
                return parse(response);
            } catch (BusinessException e) {
                quotaService.refundPhoto(userId);
                throw e;
            } catch (Exception e) {
                quotaService.refundPhoto(userId);
                log.warn("题库拍照识别失败：{}", e.getMessage());
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "题目识别失败，请稍后重试");
            }
        } finally {
            permits.release();
        }
    }

    private JsonNode callVision(AiChatClient.VisionProvider provider, ImageGuard.ImagePayload image) {
        String dataUrl = "data:" + image.mime() + ";base64,"
                + Base64.getEncoder().encodeToString(image.bytes());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", provider.model());
        body.put("temperature", 0.1);
        body.put("max_tokens", provider.maxTokens());
        body.put("messages", List.of(Map.of(
                "role", "user",
                "content", List.of(
                        Map.of("type", "text", "text", prompt()),
                        Map.of("type", "image_url", "image_url", Map.of("url", dataUrl))
                ))));

        try {
            return aiChatClient.postJson(provider.baseUrl(), provider.apiKey(), body,
                    Duration.ofSeconds(properties.getVisionTimeoutSeconds()));
        } catch (WebClientResponseException e) {
            log.warn("题库识别 vision API 返回 {}：{}", e.getStatusCode(),
                    e.getResponseBodyAsString().substring(0,
                            Math.min(300, e.getResponseBodyAsString().length())));
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "视觉模型调用失败");
        }
    }

    private QuestionExtractResult parse(JsonNode response) throws Exception {
        JsonNode choices = response == null ? null : response.path("choices");
        if (choices == null || !choices.isArray() || choices.isEmpty()) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "视觉模型没有返回结果");
        }
        String raw = choices.get(0).path("message").path("content").asText("").trim();
        if (!StringUtils.hasText(raw)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "没有识别出题目，请换一张更清晰、只拍题目的图片");
        }

        JsonNode node;
        try {
            node = objectMapper.readTree(ModelJsonRepair.repair(stripFence(raw)));
        } catch (Exception e) {
            // 模型没按 JSON 返回时，至少把原文当题干交给用户修改，不丢识别结果
            return QuestionExtractResult.builder()
                    .type(2)
                    .content(raw)
                    .options(List.of())
                    .answer("")
                    .difficulty(2)
                    .knowledgePoints(List.of())
                    .build();
        }

        String content = LatexNormalizer.wrapBareTail(node.path("content").asText("").trim());
        if (!StringUtils.hasText(content)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "没有识别出题目，请换一张更清晰、只拍题目的图片");
        }
        List<String> options = strings(node.path("options"), MAX_OPTIONS);
        int difficulty = node.path("difficulty").asInt(2);
        if (difficulty < 1 || difficulty > 3) {
            difficulty = 2;
        }
        return QuestionExtractResult.builder()
                .type(options.isEmpty() ? 2 : 1)
                .content(content)
                .options(options)
                .answer(node.path("answer").asText("").trim())
                .difficulty(difficulty)
                .knowledgePoints(strings(node.path("knowledgePoints"), MAX_KNOWLEDGE_POINTS))
                .build();
    }

    private List<String> strings(JsonNode node, int max) {
        List<String> result = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                if (result.size() >= max) {
                    break;
                }
                String value = item.asText("").trim();
                if (!value.isEmpty()) {
                    result.add(value);
                }
            }
        }
        return result;
    }

    private String stripFence(String content) {
        String value = content.trim();
        if (value.startsWith("```")) {
            int firstNewline = value.indexOf('\n');
            if (firstNewline >= 0) {
                value = value.substring(firstNewline + 1);
            }
            if (value.endsWith("```")) {
                value = value.substring(0, value.length() - 3);
            }
        }
        int start = value.indexOf('{');
        int end = value.lastIndexOf('}');
        return start >= 0 && end > start ? value.substring(start, end + 1) : value;
    }

    private String prompt() {
        return """
                你是题目转写工具。只把图片里的数学题原样整理成结构化数据，
                不要解题、不要写解析、不要输出推导步骤。
                只输出一个 JSON 对象，不要 markdown 代码块，不要任何解释：
                {
                  "content": "题干，公式用 $...$ 包裹",
                  "options": ["A. ...", "B. ..."],
                  "answer": "图片中标注的答案；没有标注就留空",
                  "difficulty": 1-3 的整数,
                  "knowledgePoints": ["极限"]
                }
                规则：
                1. 只做题目转写与结构化，禁止给出解题过程、最终答案推导或解析文字。
                2. 图片里看不清或没有的字段留空，不要编造。
                3. difficulty：1 易、2 中、3 难；判断不了填 2。
                4. 选择题 options 保留原始选项文字；填空题/大题 options 为空数组。
                5. 数学表达式必须用 $...$ 包裹，例如 $\\lim_{n\\to\\infty}$、$\\frac{1}{n^2}$；
                   没有 $ 包裹的公式前端无法渲染，会以源码形式显示，视为错误输出。
                """;
    }
}
