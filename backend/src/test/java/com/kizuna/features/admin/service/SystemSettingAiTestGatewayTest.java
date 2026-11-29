package com.kizuna.features.admin.service;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Nút "Kiểm tra key" AI của Admin (SystemSettingService.testAi) đi qua AiGateway, không tự gọi thẳng API nhà cung cấp.
 * Dùng AiGateway giả nên test không gọi AI thật; thông báo lỗi không bao giờ chứa API key.
 */
class SystemSettingAiTestGatewayTest {
    private final AiGateway gateway = mock(AiGateway.class);
    private SystemSettingService service;

    @BeforeEach
    void setUp() {
        service = new SystemSettingService(mock(EntityManager.class), mock(OperationsActorResolver.class),
                mock(OperationsCommandExecutor.class), Clock.fixed(Instant.parse("2026-11-30T00:00:00Z"), ZoneOffset.UTC));
        ReflectionTestUtils.setField(service, "aiGateway", gateway);
    }

    @Test @DisplayName("Gemini: gửi đúng nhà cung cấp, model, key qua AiGateway -> báo kết nối thành công kèm câu trả lời")
    void geminiGoesThroughGateway() throws Exception {
        when(gateway.ask(any(), anyInt(), anyInt())).thenReturn("Kết nối thành công");

        var result = service.testAi(new SystemSettingService.AiTest("GEMINI", "gemini-2.5-flash", "AIzaTEST-KEY-123456", null));

        var sent = ArgumentCaptor.forClass(AiGateway.AiRequest.class);
        verify(gateway).ask(sent.capture(), eq(5000), eq(30000));
        assertEquals("GEMINI", sent.getValue().provider());
        assertEquals("gemini-2.5-flash", sent.getValue().model());
        assertEquals("AIzaTEST-KEY-123456", sent.getValue().apiKey());
        assertEquals(true, result.get("ok"));
        assertEquals("Kết nối thành công", result.get("reply"));
    }

    @Test @DisplayName("OpenAI: địa chỉ API lấy từ AiGateway.OPENAI_BASE_URL, không ghi cứng trong SystemSettingService")
    void openAiUsesGatewayBaseUrl() throws Exception {
        when(gateway.ask(any(), anyInt(), anyInt())).thenReturn("ok");

        service.testAi(new SystemSettingService.AiTest("OPENAI", "gpt-4o-mini", "sk-test-key-1234567890abcd", null));

        var sent = ArgumentCaptor.forClass(AiGateway.AiRequest.class);
        verify(gateway).ask(sent.capture(), anyInt(), anyInt());
        assertEquals(AiGateway.OPENAI_BASE_URL, sent.getValue().baseUrl());
        assertEquals(500, sent.getValue().maxTokens());
    }

    @Test @DisplayName("Nhà cung cấp báo 401 -> báo key sai, không lộ key trong thông báo")
    void unauthorizedHidesKey() throws Exception {
        var key = "AIzaSECRET-KEY-abcdefghijklmnop";
        when(gateway.ask(any(), anyInt(), anyInt())).thenThrow(HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "Unauthorized",
                null, ("{\"error\":{\"message\":\"API key " + key + " not valid\"}}").getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));

        var result = service.testAi(new SystemSettingService.AiTest("GEMINI", "gemini-2.5-flash", key, null));

        assertEquals(false, result.get("ok"));
        var message = (String) result.get("message");
        assertTrue(message.startsWith("API key sai"), message);
        assertFalse(message.contains(key), message);
    }

    @Test @DisplayName("Không kết nối được máy chủ AI -> báo kiểm tra địa chỉ và mạng")
    void connectionFailure() throws Exception {
        when(gateway.ask(any(), anyInt(), anyInt())).thenThrow(new ResourceAccessException("timeout"));

        var result = service.testAi(new SystemSettingService.AiTest("GEMINI", "gemini-2.5-flash", "AIzaTEST-KEY-123456", null));

        assertEquals(false, result.get("ok"));
        assertTrue(((String) result.get("message")).startsWith("Không kết nối được tới máy chủ AI"));
    }

    @Test @DisplayName("SystemSettingService không còn tự ghi địa chỉ API Gemini/OpenAI")
    void noDirectApiUrlInSettingService() throws Exception {
        var source = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/com/kizuna/features/admin/service/SystemSettingService.java"), StandardCharsets.UTF_8);
        assertFalse(source.contains("generativelanguage.googleapis.com"));
        assertFalse(source.contains("api.openai.com"));
        assertFalse(source.contains("RestTemplate"));
    }
}
