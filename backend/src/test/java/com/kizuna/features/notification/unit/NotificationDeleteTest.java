package com.kizuna.features.notification.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Xóa thông báo khỏi danh sách - NotificationInboxService.delete(id).
 * Xóa mềm, chỉ với bản của chính mình; trả số chưa đọc mới.
 */
class NotificationDeleteTest extends InboxUnitTestBase {

    @Test @DisplayName("UTCID01: Xóa thông báo của mình -> đã xóa, trả số chưa đọc mới")
    void utcid01_deleteOwn() {
        when(inbox.softDelete(OWNER, NOTIFICATION)).thenReturn(true);
        when(inbox.unread(OWNER)).thenReturn(1L);
        var result = service.delete(NOTIFICATION);
        assertEquals(true, result.get("deleted"));
        assertEquals(1L, result.get("unreadCount"));
    }

    @Test @DisplayName("UTCID02: Thông báo của người khác -> 404, không xóa")
    void utcid02_someoneElses() {
        UUID other = UUID.randomUUID();
        when(inbox.softDelete(OWNER, other)).thenReturn(false);
        assertEquals(MISSING, fails(404, () -> service.delete(other)).getMessage());
        verify(inbox, never()).unread(any());
    }

    @Test @DisplayName("UTCID03: Chưa đăng nhập -> 401")
    void utcid03_notLoggedIn() {
        notLoggedIn();
        assertEquals(NOT_LOGGED_IN, fails(401, () -> service.delete(NOTIFICATION)).getMessage());
        verify(inbox, never()).softDelete(any(), any());
    }

    @Test @DisplayName("UTCID04: Cơ sở dữ liệu lỗi -> 503")
    void utcid04_databaseError() {
        when(inbox.softDelete(OWNER, NOTIFICATION)).thenThrow(dbDown());
        assertEquals(UNAVAILABLE, fails(503, () -> service.delete(NOTIFICATION)).getMessage());
    }
}
