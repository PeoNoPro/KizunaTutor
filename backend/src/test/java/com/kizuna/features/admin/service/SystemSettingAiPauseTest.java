package com.kizuna.features.admin.service;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.admin.dto.OperationsActor;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Tạm ngừng / bật lại AI: khi ngừng mọi tính năng AI nhận cấu hình rỗng, cấu hình gốc giữ nguyên. */
@DisplayName("SystemSettingService - tạm ngừng AI")
class SystemSettingAiPauseTest {
    private SystemSettingService service;
    private final UUID admin = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        var real = new SystemSettingService(mock(EntityManager.class), mock(OperationsActorResolver.class),
                mock(OperationsCommandExecutor.class), Clock.fixed(Instant.parse("2026-12-12T00:00:00Z"), ZoneOffset.UTC));
        ReflectionTestUtils.setField(real, "settingsSecret", "test-secret-key-for-aes-gcm-256bit");
        service = spy(real);
        String key = service.encrypt("gsk_test_key");
        doReturn(Optional.empty()).when(service).value(anyString());
        doReturn(Optional.of("GEMINI")).when(service).value("AI_PROVIDER");
        doReturn(Optional.of("gemini-2.5-flash")).when(service).value("AI_MODEL");
        doReturn(Optional.of(key)).when(service).value("AI_API_KEY_GEMINI");
    }

    private void paused(boolean value) {
        doReturn(value ? Optional.of("false") : Optional.empty()).when(service).value("AI_ENABLED");
    }

    private void allowSave() {
        doReturn(new OperationsActor(admin, "ROLE_ADMIN", "Admin", "admin@kizuna.vn", false)).when(service).lockFor(anyString(), anyLong());
        doNothing().when(service).save(anyString(), anyString(), anyString(), anyString(), anyString(), any(), anyString(), anyString(), anyString(), anyString());
        doReturn(Map.of()).when(service).ai();
    }

    @Test @DisplayName("Đang bật (chưa có khóa AI_ENABLED) -> aiChoice trả cấu hình thật")
    void enabledByDefault() {
        paused(false);
        var ai = service.aiChoice();
        assertEquals("GEMINI", ai.provider());
        assertEquals("gsk_test_key", ai.apiKey());
    }

    @Test @DisplayName("Đang tạm ngừng -> aiChoice trả rỗng nên các tính năng AI báo chưa khả dụng")
    void pausedReturnsEmptyChoice() {
        paused(true);
        var ai = service.aiChoice();
        assertEquals("", ai.provider());
        assertEquals("", ai.apiKey());
    }

    @Test @DisplayName("Tạm ngừng -> ghi AI_ENABLED=false và một dòng lịch sử AI")
    void pauseSavesAndAudits() {
        paused(false); allowSave();
        service.updateAiStatus(new SystemSettingService.AiStatusUpdate(false, 3L, "Hết hạn mức"));
        verify(service).save(eq("AI_ENABLED"), eq("BOOLEAN"), anyString(), eq("true"), eq("false"), eq(admin), eq("Hết hạn mức"),
                eq(SystemSettingService.AI_KEY), eq("Đang bật"), eq("Tạm ngừng AI"));
    }

    @Test @DisplayName("Bật lại khi đang ngừng -> ghi AI_ENABLED=true")
    void resumeSaves() {
        paused(true); allowSave();
        service.updateAiStatus(new SystemSettingService.AiStatusUpdate(true, 4L, "Đã có key mới"));
        verify(service).save(eq("AI_ENABLED"), anyString(), anyString(), eq("false"), eq("true"), eq(admin), anyString(),
                eq(SystemSettingService.AI_KEY), eq("Đang tạm ngừng"), eq("Bật lại AI"));
    }

    @Test @DisplayName("Yêu cầu trùng trạng thái hiện tại -> 400, không ghi gì")
    void sameStateRejected() {
        paused(false); allowSave();
        var ex = assertThrows(BusinessException.class,
                () -> service.updateAiStatus(new SystemSettingService.AiStatusUpdate(true, 3L, "Lý do")));
        assertEquals("AI đang bật rồi.", ex.getMessage());
        verify(service, never()).save(anyString(), anyString(), anyString(), anyString(), anyString(), any(), anyString(), anyString(), anyString(), anyString());
    }
}
