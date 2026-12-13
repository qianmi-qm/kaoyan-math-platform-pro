package com.kaoyan.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.kaoyan.platform.ai.config.AiProperties;
import java.net.URI;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * OpenAI 兼容接口的最小客户端。
 * 只负责：拼 URL、带 Bearer、发 JSON；不掺业务。
 * 讲解用流式 WebClient，拍照搜题/补答案用 postJson。
 */
@Component
public class AiChatClient {

    private final WebClient.Builder builder;

    public AiChatClient(WebClient.Builder builder) {
        this.builder = builder;
    }

    public WebClient webClient(String baseUrl, String apiKey) {
        // 必须 clone：WebClient.Builder 可变且非线程安全，直接改共享 builder 会导致并发下串改 Authorization 头
        return builder.clone()
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .build();
    }

    public String completionsUrl(String baseUrl) {
        return baseUrl.replaceAll("/+$", "") + "/chat/completions";
    }

    public JsonNode postJson(String baseUrl, String apiKey, Object body, Duration timeout) {
        return webClient(baseUrl, apiKey)
                .post()
                .uri(URI.create(completionsUrl(baseUrl)))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .block(timeout);
    }

    /**
     * 视觉识别专用 provider：配了 ZHIPU_API_KEY 就走智谱 GLM-4V-Flash，
     * 否则回退到原来的 vision-* 配置，老部署不改环境变量也能继续用。
     */
    /**
     * 智谱视觉 provider，仅供「我的题库」录入使用。
     * 模型名用 zhipuVisionModel 而不是 visionModel：
     * 后者是拍照搜题（DeepSeek）的模型，两者混用必然有一边拿到对方的模型名而 400。
     */
    public VisionProvider visionProvider(AiProperties properties) {
        if (StringUtils.hasText(properties.getZhipuApiKey())) {
            return new VisionProvider(properties.getZhipuBaseUrl(), properties.getZhipuApiKey(),
                    properties.getZhipuVisionModel(), properties.getZhipuMaxTokens());
        }
        return new VisionProvider(properties.getVisionBaseUrl(), properties.getVisionApiKey(),
                properties.getVisionModel(), properties.getVisionMaxTokens());
    }

    public record VisionProvider(String baseUrl, String apiKey, String model, int maxTokens) {

        public boolean configured() {
            return StringUtils.hasText(baseUrl)
                    && StringUtils.hasText(apiKey)
                    && StringUtils.hasText(model);
        }
    }
}
