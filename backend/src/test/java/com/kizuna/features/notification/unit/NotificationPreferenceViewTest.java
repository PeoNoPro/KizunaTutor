package com.kizuna.features.notification.unit;

import com.kizuna.features.notification.repository.NotificationInboxRepository.Preference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Xem tùy chọn nhận thông báo - NotificationInboxService.preferences().
 * Luôn trả đủ 6 nhóm theo thứ tự cố định; nhóm chưa thiết lập: bật Trong ứng dụng; Email bật sẵn cho Học thử và
 * Kết nối gia sư, tắt các nhóm khác (FR-006).
 */
class NotificationPreferenceViewTest extends InboxUnitTestBase {
    private static final List<String> ORDER = List.of("SYSTEM", "TRIAL", "CONNECTION", "ASSIGNMENT", "PAYMENT", "TICKET");

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> groups(Map<String, Object> view) { return (List<Map<String, Object>>) view.get("groups"); }

    @Test @DisplayName("UTCID01: Chưa thiết lập lần nào -> đủ 6 nhóm, bật Trong ứng dụng; Email bật sẵn cho Học thử, Kết nối gia sư, tắt nhóm khác; phiên bản 0")
    void utcid01_defaults() {
        when(inbox.preferences(OWNER)).thenReturn(Map.of());
        when(inbox.preferenceVersion(OWNER)).thenReturn(0L);

        var view = service.preferences();

        assertEquals(ORDER, groups(view).stream().map(g -> g.get("type")).toList());
        var emailOn = Set.of("TRIAL", "CONNECTION");
        groups(view).forEach(g -> {
            assertEquals(true, g.get("inAppEnabled"));
            assertEquals(emailOn.contains(g.get("type")), g.get("emailEnabled"), "emailEnabled của " + g.get("type"));
        });
        assertEquals(0L, view.get("version"));
    }

    @Test @DisplayName("UTCID02: Đã lưu riêng nhóm Hỗ trợ (bật Email) -> nhóm đó theo giá trị đã lưu, nhóm khác giữ mặc định")
    void utcid02_savedGroupOverridesDefault() {
        when(inbox.preferences(OWNER)).thenReturn(Map.of("TICKET", new Preference("TICKET", false, true)));
        when(inbox.preferenceVersion(OWNER)).thenReturn(4L);

        var view = service.preferences();

        var ticket = groups(view).get(5);
        assertEquals("Hỗ trợ", ticket.get("typeLabel"));
        assertEquals(false, ticket.get("inAppEnabled"));
        assertEquals(true, ticket.get("emailEnabled"));
        assertEquals(false, groups(view).get(0).get("emailEnabled"));
        assertEquals(4L, view.get("version"));
    }

    @Test @DisplayName("UTCID03: Chưa đăng nhập -> 401")
    void utcid03_notLoggedIn() {
        notLoggedIn();
        assertEquals(NOT_LOGGED_IN, fails(401, service::preferences).getMessage());
    }

    @Test @DisplayName("UTCID04: Cơ sở dữ liệu lỗi -> 503")
    void utcid04_databaseError() {
        when(inbox.preferences(OWNER)).thenThrow(dbDown());
        assertEquals(UNAVAILABLE, fails(503, service::preferences).getMessage());
    }
}
