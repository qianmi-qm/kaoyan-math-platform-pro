package com.kaoyan.platform.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaoyan.platform.ai.config.AiProperties;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class PhotoSearchServiceTest {

    @Mock
    private AiQuotaService quotaService;
    @Mock
    private AiChatClient aiChatClient;
    @Mock
    private com.kaoyan.platform.ai.embedding.SimilarityService similarityService;

    private PhotoSearchService service;
    private AiProperties properties;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.setVisionApiKey("");
        properties.setVisionBaseUrl("https://api.example.com/v1");
        service = new PhotoSearchService(properties, quotaService,
                new ObjectMapper(), aiChatClient, similarityService);
    }

    @Test
    @DisplayName("拍照搜题：空文件拒绝")
    void rejectsEmptyFile() {
        MockMultipartFile file = new MockMultipartFile("file", "q.jpg", "image/jpeg", new byte[0]);
        assertThrows(BusinessException.class, () -> service.search(1L, file));
        verifyNoInteractions(quotaService);
    }

    @Test
    @DisplayName("拍照搜题：非图片拒绝")
    void rejectsNonImage() {
        MockMultipartFile file = new MockMultipartFile("file", "q.txt", "text/plain",
                "not an image".getBytes());
        assertThrows(BusinessException.class, () -> service.search(1L, file));
        verifyNoInteractions(quotaService);
    }

    @Test
    @DisplayName("拍照搜题：未配置视觉 key 时提示，不扣配额")
    void rejectsWhenNoVisionKey() {
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0};
        MockMultipartFile file = new MockMultipartFile("file", "q.png", "image/png", png);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.search(1L, file));
        org.junit.jupiter.api.Assertions.assertTrue(e.getMessage().contains("视觉模型"));
        verifyNoInteractions(quotaService);
    }

    @Test
    @DisplayName("拍照搜题：周免费与卡密都用完时拒绝，不调视觉模型")
    void rejectsWhenQuotaExhausted() {
        properties.setVisionApiKey("test-key");
        properties.setVisionModel("deepseek-flash");
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0};
        MockMultipartFile file = new MockMultipartFile("file", "q.png", "image/png", png);
        when(quotaService.tryConsume(1L)).thenReturn(null);

        BusinessException e = assertThrows(BusinessException.class, () -> service.search(1L, file));

        assertEquals(ErrorCode.QUOTA_EXHAUSTED, e.getErrorCode());
        // 配额耗尽后不能真的发起模型请求
        verify(aiChatClient, never()).postJson(any(), any(), any(), any());
    }
}
