package com.kizuna.features.notification.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Xem chi tiết thông báo - NotificationInboxService.detail(id).
 * Chỉ đọc, không tự đánh dấu đã đọc (giao diện gọi markRead sau). Bản của người khác hoặc đã xóa coi như không tồn tại.
 */
class NotificationDetailTest extends InboxUnitTestBase {

    @Test @DisplayName("UTCID01: Mở thông báo của chính mình -> trả đầy đủ nội dung, nhóm, đường dẫn; không tự đánh dấu đã đọc")
    void utcid01_ownNotification() {
        String content = "a".repeat(500);
        when(inbox.find(OWNER, NOTIFICATION)).thenReturn(Optional.of(item(NOTIFICATION, content, false)));

        var result = service.detail(NOTIFICATION);

        assertEquals(content, result.get("content"));
        assertFalse(result.containsKey("preview"));
        assertEquals("Hỗ trợ", result.get("typeLabel"));
        assertEquals("/learner/support/tickets/1", result.get("actionPath"));
        assertEquals(false, result.get("isRead"));
        verify(inbox, never()).markRead(any(), any());
    }

    @Test @DisplayName("UTCID02: Thông báo đã đọc trước đó -> trả kèm thời điểm đã đọc")
    void utcid02_alreadyRead() {
        when(inbox.find(OWNER, NOTIFICATION)).thenReturn(Optional.of(item(NOTIFICATION, "Nội dung", true)));
        var result = service.detail(NOTIFICATION);
        assertEquals(true, result.get("isRead"));
        assertEquals(RECEIVED.plusMinutes(5), result.get("readAt"));
    }

    @Test @DisplayName("UTCID03: Thông báo của người khác hoặc đã xóa -> 404 'Không tìm thấy thông báo hoặc thông báo đã bị xóa.'")
    void utcid03_someoneElsesOrDeleted() {
        UUID other = UUID.randomUUID();
        when(inbox.find(OWNER, other)).thenReturn(Optional.empty());
        assertEquals(MISSING, fails(404, () -> service.detail(other)).getMessage());
    }

    @Test @DisplayName("UTCID04: Chưa đăng nhập -> 401")
    void utcid04_notLoggedIn() {
        notLoggedIn();
        assertEquals(NOT_LOGGED_IN, fails(401, () -> service.detail(NOTIFICATION)).getMessage());
        verify(inbox, never()).find(any(), any());
    }

    @Test @DisplayName("UTCID05: Tài khoản đã bị khóa -> 403")
    void utcid05_lockedAccount() {
        lockedAccount();
        assertEquals(NO_ACCESS, fails(403, () -> service.detail(NOTIFICATION)).getMessage());
        verify(inbox, never()).find(any(), any());
    }

    @Test @DisplayName("UTCID06: Cơ sở dữ liệu lỗi -> 503")
    void utcid06_databaseError() {
        when(inbox.find(OWNER, NOTIFICATION)).thenThrow(dbDown());
        assertEquals(UNAVAILABLE, fails(503, () -> service.detail(NOTIFICATION)).getMessage());
    }
}
