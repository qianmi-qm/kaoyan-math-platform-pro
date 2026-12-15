package com.kaoyan.platform.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

class AiChatClientTest {

    @Test
    @DisplayName("chat completions URL 去掉尾部斜杠")
    void buildsUrl() {
        AiChatClient client = new AiChatClient(WebClient.builder());
        assertEquals("https://api.deepseek.com/chat/completions",
                client.completionsUrl("https://api.deepseek.com/"));
    }

    @Test
    @DisplayName("不同 provider 构造 WebClient 互不污染共享 Builder 的 Authorization 头")
    void webClientClonesBuilderPerCall() {
        List<String> seenAuth = new ArrayList<>();
        WebClient.Builder shared = WebClient.builder().exchangeFunction(req -> {
            seenAuth.add(req.headers().getFirst(HttpHeaders.AUTHORIZATION));
            return Mono.just(ClientResponse.create(HttpStatus.OK).body("{}").build());
        });
        AiChatClient client = new AiChatClient(shared);

        WebClient deepseek = client.webClient("https://api.deepseek.com/v1", "key-a");
        WebClient zhipu = client.webClient("https://open.bigmodel.cn/api/paas/v4", "key-b");
        deepseek.get().uri("/test").retrieve().bodyToMono(String.class).block();
        zhipu.get().uri("/test").retrieve().bodyToMono(String.class).block();

        assertEquals(List.of("Bearer key-a", "Bearer key-b"), seenAuth);
    }
}
