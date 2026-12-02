package com.kaoyan.platform.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {

    /** 总开关；关闭时直接走解析降级 */
    private boolean enabled = true;

    /** OpenAI 兼容接口的 base url，例如 https://api.deepseek.com/v1 */
    private String baseUrl = "";

    /** 为空时直接降级，不发起网络请求 */
    private String apiKey = "";

    private String model = "deepseek-chat";

    private int timeoutSeconds = 60;

    /** 拼进 prompt 的上下文字符上限，控制 token */
    private int maxContextChars = 4000;

    /** 拍照搜题：OpenAI 兼容 vision 接口 */
    private boolean visionEnabled = true;
    private String visionBaseUrl = "";
    private String visionApiKey = "";
    private String visionModel = "glm-4v-flash";
    private int visionTimeoutSeconds = 90;
    private int visionMaxImageMb = 8;
    /**
     * 拍照搜题（DeepSeek）单次输出上限。
     * 复杂题（手写 + 多行公式）1024 会被截断到 content 为空，必须给足。
     */
    private int visionMaxTokens = 4096;
    /** 智谱 GLM-4V 限制 max_tokens ≤ 1024，单独配置避免把 DS 的上限带过去 */
    private int zhipuMaxTokens = 1024;

    /**
     * 智谱视觉专用 provider：只用于图片识别（题干转写），文字讲解仍走 base-url。
     * zhipuApiKey 为空时回退到上面的 vision-* 配置，避免老部署必须改配置才能启动。
     */
    private String zhipuApiKey = "";
    private String zhipuBaseUrl = "https://open.bigmodel.cn/api/paas/v4";
    /**
     * 智谱视觉模型名。与 vision-model 分开配置：
     * 拍照搜题走 DeepSeek（vision-model），题库录入走智谱（本字段），
     * 共用一个字段会导致其中一边拿到对方的模型名而 400。
     */
    private String zhipuVisionModel = "glm-4v-flash";

    /** 公共题讲解共享缓存开关；关闭后公共题和自建题一样每次按用户缓存/扣配额 */
    private PublicCache publicCache = new PublicCache();

    /** 题目向量召回；关闭时相似题退回原随机取题，拍照查重不标记命中 */
    private Embedding embedding = new Embedding();

    @Data
    public static class PublicCache {
        private boolean enabled = true;
    }

    @Data
    public static class Embedding {
        private boolean enabled = false;
        /** 为空时回退到 zhipu-base-url */
        private String baseUrl = "";
        /** 为空时回退到 zhipu-api-key */
        private String apiKey = "";
        private String model = "embedding-3";
        /**
         * 智谱 embedding-3 默认 2048 维，必须显式传 dimensions 才能拿到 1024。
         * 存进去和查出来必须同维，否则点积会错位。
         */
        private int dim = 1024;
        private int topK = 5;
        /** 相似题推荐的准入分数 */
        private double minScore = 0.62;
        /**
         * 拍照查重的准入分数，比推荐阈值高：
         * 查重会告诉用户"这题题库里有"，误报的成本比漏报高，
         * 宁可漏判也不能把不同题说成同一道。
         */
        private double duplicateMinScore = 0.75;
        /** 单批最多 16 条，和接口限制对齐 */
        private int batchSize = 16;
        private int timeoutSeconds = 15;
    }
}
