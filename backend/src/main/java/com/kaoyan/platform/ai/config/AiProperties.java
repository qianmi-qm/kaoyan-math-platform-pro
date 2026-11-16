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
     * 智谱视觉专用 provider：只用于图片识别（题干转写），文字讲解仍走 base-url。
     * zhipuApiKey 为空时回退到上面的 vision-* 配置，避免老部署必须改配置才能启动。
     */
    private String zhipuApiKey = "";
    private String zhipuBaseUrl = "https://open.bigmodel.cn/api/paas/v4";

    /** 公共题讲解共享缓存开关；关闭后公共题和自建题一样每次按用户缓存/扣配额 */
    private PublicCache publicCache = new PublicCache();

    @Data
    public static class PublicCache {
        private boolean enabled = true;
    }
}
