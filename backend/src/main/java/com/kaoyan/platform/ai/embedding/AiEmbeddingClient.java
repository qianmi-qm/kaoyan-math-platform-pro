package com.kaoyan.platform.ai.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.kaoyan.platform.ai.config.AiProperties;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

/**
 * OpenAI 兼容的 /embeddings 客户端。
 *
 * <p>只做三件事：拼请求、解析 data[].embedding、L2 归一化。
 * 归一化放在这里而不是打分时：归一化之后余弦相似度退化为点积，
 * 千级全量暴力扫描能省掉每次的两次模长计算。
 *
 * <p>为什么要显式传 dimensions：智谱 embedding-3 默认 2048 维，
 * 不传就会拿到 2048 维，和配置里的 1024 对不上，存进去后查询必然错位。
 */
@Component
public class AiEmbeddingClient {

    private static final Logger log = LoggerFactory.getLogger(AiEmbeddingClient.class);

    private final WebClient.Builder builder;
    private final AiProperties properties;

    public AiEmbeddingClient(WebClient.Builder builder, AiProperties properties) {
        this.builder = builder;
        this.properties = properties;
    }

    /** 配置齐全才认为可用；缺 key 时整个向量能力视为关闭，调用方走降级 */
    public boolean configured() {
        AiProperties.Embedding cfg = properties.getEmbedding();
        return cfg.isEnabled()
                && StringUtils.hasText(resolveBaseUrl())
                && StringUtils.hasText(resolveApiKey());
    }

    /**
     * 批量嵌入，返回顺序与入参严格一致。
     * 失败抛业务异常，由调用方决定降级——上层绝不能让向量故障打断主链路。
     */
    public List<float[]> embedBatch(List<String> texts) {
        List<float[]> result = new ArrayList<>(texts.size());
        AiProperties.Embedding cfg = properties.getEmbedding();
        int batchSize = Math.max(1, Math.min(16, cfg.getBatchSize()));
        for (int start = 0; start < texts.size(); start += batchSize) {
            List<String> slice = texts.subList(start, Math.min(texts.size(), start + batchSize));
            result.addAll(requestBatch(slice));
        }
        return result;
    }

    public float[] embedOne(String text) {
        return embedBatch(List.of(text)).get(0);
    }

    private List<float[]> requestBatch(List<String> slice) {
        AiProperties.Embedding cfg = properties.getEmbedding();
        String baseUrl = resolveBaseUrl();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", cfg.getModel());
        body.put("input", slice);
        // 显式指定维度：不同 provider 默认值不同，存查必须同维
        body.put("dimensions", cfg.getDim());

        JsonNode response;
        try {
            response = builder.clone()
                    .baseUrl(baseUrl)
                    .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + resolveApiKey())
                    .build()
                    .post()
                    .uri(URI.create(baseUrl.replaceAll("/+$", "") + "/embeddings"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block(Duration.ofSeconds(Math.max(3, cfg.getTimeoutSeconds())));
        } catch (WebClientResponseException e) {
            // 只截前 200 字符，避免把整段响应体刷进日志
            String detail = e.getResponseBodyAsString();
            log.warn("embedding 接口返回 {}：{}", e.getStatusCode(),
                    detail.substring(0, Math.min(200, detail.length())));
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "向量服务调用失败");
        } catch (Exception e) {
            log.warn("embedding 接口调用异常：{}", e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "向量服务调用失败");
        }

        JsonNode data = response == null ? null : response.path("data");
        if (data == null || !data.isArray() || data.size() != slice.size()) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "向量服务返回条数不匹配");
        }
        float[][] ordered = new float[slice.size()][];
        int seq = 0;
        for (JsonNode item : data) {
            JsonNode embedding = item.path("embedding");
            if (!embedding.isArray() || embedding.isEmpty()) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "向量服务返回空向量");
            }
            float[] vector = new float[embedding.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) embedding.get(i).asDouble();
            }
            if (vector.length != cfg.getDim()) {
                // 维度不符说明 provider 忽略了 dimensions，继续存会让后续点积错位
                throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                        "向量维度不符：期望 " + cfg.getDim() + "，实际 " + vector.length);
            }
            int idx = item.has("index") && item.get("index").isInt() ? item.get("index").asInt() : seq;
            if (idx < 0 || idx >= ordered.length || ordered[idx] != null) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "向量服务返回索引异常");
            }
            ordered[idx] = normalize(vector);
            seq++;
        }
        return java.util.Arrays.asList(ordered);
    }

    private String resolveBaseUrl() {
        AiProperties.Embedding cfg = properties.getEmbedding();
        return StringUtils.hasText(cfg.getBaseUrl()) ? cfg.getBaseUrl() : properties.getZhipuBaseUrl();
    }

    private String resolveApiKey() {
        AiProperties.Embedding cfg = properties.getEmbedding();
        return StringUtils.hasText(cfg.getApiKey()) ? cfg.getApiKey() : properties.getZhipuApiKey();
    }

    /** L2 归一化：之后余弦相似度可以直接用点积代替 */
    static float[] normalize(float[] vector) {
        double sum = 0;
        for (float value : vector) {
            sum += (double) value * value;
        }
        double norm = Math.sqrt(sum);
        if (norm < 1e-8) {
            return vector;
        }
        float[] normalized = new float[vector.length];
        for (int i = 0; i < vector.length; i++) {
            normalized[i] = (float) (vector[i] / norm);
        }
        return normalized;
    }
}
