package com.kizuna.features.admin.service;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.Optional;

import static com.kizuna.features.admin.service.SystemSettingService.ATTACHMENT_KEY;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-11: Đọc giới hạn tệp đính kèm cho FE-10 - SystemSettingService.attachmentMaxBytes().
 * Spec 011 FR-025 (chốt 2026-11-22): 1 MB = 1.000.000 byte, mặc định 10 MB. Giá trị đang lưu hỏng hoặc ngoài 1–10
 * thì giữ mức trần 10 MB thay vì chặn việc gửi yêu cầu hỗ trợ.
 */
class AttachmentMaxBytesTest {
    private final SystemSettingService service = spy(new SystemSettingService(mock(EntityManager.class), mock(OperationsActorResolver.class),
            mock(OperationsCommandExecutor.class), Clock.systemUTC()));

    private long maxBytesWhenStored(String value) {
        doReturn(Optional.ofNullable(value)).when(service).value(ATTACHMENT_KEY);
        return service.attachmentMaxBytes();
    }

    @Test @DisplayName("UTCID01: Admin đã đặt 5 MB -> 5.000.000 byte")
    void utcid01_configured() { assertEquals(5_000_000L, maxBytesWhenStored("5")); }

    @Test @DisplayName("UTCID02: Chưa cấu hình -> mặc định 10 MB = 10.000.000 byte")
    void utcid02_default() { assertEquals(10_000_000L, maxBytesWhenStored(null)); }

    @Test @DisplayName("UTCID03: Đặt 1 MB (biên dưới) -> 1.000.000 byte")
    void utcid03_oneMegabyte() { assertEquals(1_000_000L, maxBytesWhenStored("1")); }

    @Test @DisplayName("UTCID04: Giá trị đang lưu là 0 (dưới biên) -> giữ mức trần 10 MB")
    void utcid04_zeroStored() { assertEquals(10_000_000L, maxBytesWhenStored("0")); }

    @Test @DisplayName("UTCID05: Giá trị đang lưu là 11 (vượt biên) -> giữ mức trần 10 MB")
    void utcid05_elevenStored() { assertEquals(10_000_000L, maxBytesWhenStored("11")); }

    @Test @DisplayName("UTCID06: Giá trị đang lưu không phải số ('abc') -> giữ mức trần 10 MB")
    void utcid06_notNumber() { assertEquals(10_000_000L, maxBytesWhenStored("abc")); }
}
