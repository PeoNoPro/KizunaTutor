package com.kizuna.features.notification.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Đánh dấu đã đọc - NotificationInboxService.markRead(id).
 * Trả thời điểm đọc và số chưa đọc mới cho chuông thông báo. Đọc lại thì vẫn thành công (kho dữ liệu giữ thời điểm đọc lần đầu).
 */
class NotificationReadTest extends InboxUnitTestBase {

    @Test @DisplayName("UTCID01: Mark own unread notification -> read, returns read time and remaining unread count")
    void utcid01_markUnread() {
        when(inbox.markRead(OWNER, NOTIFICATION)).thenReturn(true);
        when(inbox.find(OWNER, NOTIFICATION)).thenReturn(Optional.of(item(NOTIFICATION, "Nội dung", true)));
        when(inbox.unread(OWNER)).thenReturn(1L);

        var result = service.markRead(NOTIFICATION);

        assertEquals(true, result.get("isRead"));
        assertEquals(RECEIVED.plusMinutes(5), result.get("readAt"));
        assertEquals(1L, result.get("unreadCount"));
    }

    @Test @DisplayName("UTCID02: Mark an already read notification again -> still succeeds, first read time kept")
    void utcid02_markAgain() {
        when(inbox.markRead(OWNER, NOTIFICATION)).thenReturn(true);
        when(inbox.find(OWNER, NOTIFICATION)).thenReturn(Optional.of(item(NOTIFICATION, "Nội dung", true)));
        when(inbox.unread(OWNER)).thenReturn(0L);

        var result = service.markRead(NOTIFICATION);

        assertEquals(RECEIVED.plusMinutes(5), result.get("readAt"));
        assertEquals(0L, result.get("unreadCount"));
    }

    @Test @DisplayName("UTCID03: Another user's or deleted notification -> 404, unread count not recalculated")
    void utcid03_someoneElsesOrDeleted() {
        UUID other = UUID.randomUUID();
        when(inbox.markRead(OWNER, other)).thenReturn(false);
        assertEquals(MISSING, fails(404, () -> service.markRead(other)).getMessage());
        verify(inbox, never()).unread(any());
    }

    @Test @DisplayName("UTCID04: Not logged in -> 401, nothing written")
    void utcid04_notLoggedIn() {
        notLoggedIn();
        assertEquals(NOT_LOGGED_IN, fails(401, () -> service.markRead(NOTIFICATION)).getMessage());
        verify(inbox, never()).markRead(any(), any());
    }

    @Test @DisplayName("UTCID05: Account locked -> 403, nothing written")
    void utcid05_lockedAccount() {
        lockedAccount();
        assertEquals(NO_ACCESS, fails(403, () -> service.markRead(NOTIFICATION)).getMessage());
        verify(inbox, never()).markRead(any(), any());
    }

    @Test @DisplayName("UTCID06: Database error while writing -> 503")
    void utcid06_databaseError() {
        when(inbox.markRead(OWNER, NOTIFICATION)).thenThrow(dbDown());
        assertEquals(UNAVAILABLE, fails(503, () -> service.markRead(NOTIFICATION)).getMessage());
    }
}
