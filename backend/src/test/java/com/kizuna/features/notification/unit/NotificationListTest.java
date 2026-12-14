package com.kizuna.features.notification.unit;

import com.kizuna.features.notification.repository.NotificationInboxRepository.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Xem danh sách thông báo - NotificationInboxService.list(read, type, fromDate, toDate, page, size).
 * Lọc theo đã đọc/chưa đọc, nhóm, khoảng ngày (giờ Việt Nam); trang từ 0, mỗi trang 1–50; nội dung rút gọn 160 ký tự.
 */
class NotificationListTest extends InboxUnitTestBase {

    @BeforeEach
    void emptyPage() {
        when(inbox.pageWithTotals(any(), anyBoolean(), any(), any(), any(), anyInt(), anyInt())).thenReturn(new Page(List.of(), 0, 0));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> result) { return (List<Map<String, Object>>) result.get("items"); }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: No filter, page 0 size 20 -> own notifications with total, total pages and unread count")
    void utcid01_listAll() {
        when(inbox.pageWithTotals(OWNER, false, null, null, null, 0, 20))
                .thenReturn(new Page(List.of(item(NOTIFICATION, "Nhân viên đã trả lời yêu cầu của bạn.", false)), 41, 2));

        var result = service.list(null, null, null, null, 0, 20);

        var first = items(result).get(0);
        assertEquals(NOTIFICATION, first.get("id"));
        assertEquals("Hỗ trợ", first.get("typeLabel"));
        assertEquals("Nhân viên đã trả lời yêu cầu của bạn.", first.get("preview"));
        assertFalse(first.containsKey("content"), "Danh sách chỉ trả bản rút gọn");
        assertEquals(false, first.get("isRead"));
        assertEquals(41L, result.get("totalElements"));
        assertEquals(3L, result.get("totalPages"));
        assertEquals(2L, result.get("unreadCount"));
    }

    @Test @DisplayName("UTCID02: Filter unread and category Support -> filters passed to the repository")
    void utcid02_filterUnreadAndType() {
        service.list("unread", "TICKET", null, null, 0, 20);
        verify(inbox).pageWithTotals(OWNER, true, "TICKET", null, null, 0, 20);
    }

    @Test @DisplayName("UTCID03: Filter from 01/11 to 20/11 -> from 00:00 01/11 to before 00:00 21/11 (Vietnam time)")
    void utcid03_filterDateRange() {
        service.list("all", null, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 20), 0, 20);
        verify(inbox).pageWithTotals(OWNER, false, null,
                OffsetDateTime.parse("2026-11-01T00:00:00+07:00"), OffsetDateTime.parse("2026-11-21T00:00:00+07:00"), 0, 20);
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID04: Content exactly 160 characters (boundary) -> shown in full, no ellipsis")
    void utcid04_preview160() {
        when(inbox.pageWithTotals(any(), anyBoolean(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new Page(List.of(item(NOTIFICATION, "a".repeat(160), false)), 1, 1));
        assertEquals("a".repeat(160), items(service.list(null, null, null, null, 0, 20)).get(0).get("preview"));
    }

    @Test @DisplayName("UTCID05: Content 161 characters (over boundary) -> cut to 160 characters with an ellipsis")
    void utcid05_preview161() {
        when(inbox.pageWithTotals(any(), anyBoolean(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new Page(List.of(item(NOTIFICATION, "a".repeat(161), false)), 1, 1));
        assertEquals("a".repeat(160) + "…", items(service.list(null, null, null, null, 0, 20)).get(0).get("preview"));
    }

    @Test @DisplayName("UTCID06: Page size 1 (lower boundary) -> valid")
    void utcid06_size1() {
        service.list(null, null, null, null, 0, 1);
        verify(inbox).pageWithTotals(OWNER, false, null, null, null, 0, 1);
    }

    @Test @DisplayName("UTCID07: Page size 50 (upper boundary) -> valid")
    void utcid07_size50() {
        service.list(null, null, null, null, 0, 50);
        verify(inbox).pageWithTotals(OWNER, false, null, null, null, 0, 50);
    }

    @Test @DisplayName("UTCID08: Page size 51 (over boundary) -> 400")
    void utcid08_size51() {
        assertEquals(INVALID, fails(400, () -> service.list(null, null, null, null, 0, 51)).getMessage());
        verifyNoInteractions(inbox);
    }

    @Test @DisplayName("UTCID09: Page size 0 (below boundary) -> 400")
    void utcid09_size0() {
        fails(400, () -> service.list(null, null, null, null, 0, 0));
        verifyNoInteractions(inbox);
    }

    @Test @DisplayName("UTCID10: From date equals to date (boundary) -> valid, whole day included")
    void utcid10_sameDay() {
        service.list(null, null, LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 20), 0, 20);
        verify(inbox).pageWithTotals(OWNER, false, null,
                OffsetDateTime.parse("2026-11-20T00:00:00+07:00"), OffsetDateTime.parse("2026-11-21T00:00:00+07:00"), 0, 20);
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID11: Negative page -> 400")
    void utcid11_negativePage() {
        fails(400, () -> service.list(null, null, null, null, -1, 20));
        verifyNoInteractions(inbox);
    }

    @Test @DisplayName("UTCID12: Invalid read filter ('old') -> 400")
    void utcid12_unknownReadFilter() {
        assertEquals(INVALID, fails(400, () -> service.list("old", null, null, null, 0, 20)).getMessage());
        verifyNoInteractions(inbox);
    }

    @Test @DisplayName("UTCID13: Notification category not in the list ('CHAT') -> 400")
    void utcid13_unknownType() {
        assertEquals(INVALID, fails(400, () -> service.list(null, "CHAT", null, null, 0, 20)).getMessage());
        verifyNoInteractions(inbox);
    }

    @Test @DisplayName("UTCID14: From date after to date -> 400 'Ngày bắt đầu phải trước ngày kết thúc.'")
    void utcid14_fromAfterTo() {
        assertEquals("Ngày bắt đầu phải trước ngày kết thúc.",
                fails(400, () -> service.list(null, null, LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 20), 0, 20)).getMessage());
        verifyNoInteractions(inbox);
    }

    @Test @DisplayName("UTCID15: Not logged in -> 401 'Vui lòng đăng nhập để tiếp tục.'")
    void utcid15_notLoggedIn() {
        notLoggedIn();
        assertEquals(NOT_LOGGED_IN, fails(401, () -> service.list(null, null, null, null, 0, 20)).getMessage());
    }

    @Test @DisplayName("UTCID16: Account locked -> 403 'Tài khoản hiện không có quyền sử dụng chức năng này.'")
    void utcid16_lockedAccount() {
        lockedAccount();
        assertEquals(NO_ACCESS, fails(403, () -> service.list(null, null, null, null, 0, 20)).getMessage());
        verify(inbox, never()).pageWithTotals(any(), anyBoolean(), any(), any(), any(), anyInt(), anyInt());
    }

    @Test @DisplayName("UTCID17: Database error while loading the list -> 503 'Tạm thời chưa tải được thông báo…'")
    void utcid17_databaseError() {
        when(inbox.pageWithTotals(any(), anyBoolean(), any(), any(), any(), anyInt(), anyInt())).thenThrow(dbDown());
        assertEquals(UNAVAILABLE, fails(503, () -> service.list(null, null, null, null, 0, 20)).getMessage());
    }
}
