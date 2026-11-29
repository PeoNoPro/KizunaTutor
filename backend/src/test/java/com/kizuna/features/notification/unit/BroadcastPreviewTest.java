package com.kizuna.features.notification.unit;

import com.kizuna.features.notification.service.NotificationBroadcastService.BroadcastRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Xem trước thông báo nhóm - NotificationBroadcastService.preview(BroadcastRequest).
 * Kiểm tra nội dung, người nhận, kênh, giờ hẹn rồi đếm số người nhận dự kiến; không lưu, không gửi.
 * Tiêu đề 1–150 ký tự, một dòng; nội dung 1–10.000 ký tự; hẹn giờ tối đa 366 ngày.
 */
class BroadcastPreviewTest extends BroadcastUnitTestBase {

    private static BroadcastRequest withText(String title, String content) {
        return toRoles(title, content, List.of("ROLE_TUTOR"), List.of("IN_APP"), null, null);
    }

    private String rejected(BroadcastRequest request) {
        as(ADMIN_ACTOR);
        String message = fails(400, () -> service.preview(request)).getMessage();
        verify(dispatches, never()).estimate(any());
        return message;
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Manager targets Tutors and Learners via In-app -> estimated recipients returned, recipient labels in fixed order")
    void utcid01_previewRoles() {
        as(MANAGER_ACTOR);
        when(dispatches.estimate(List.of("ROLE_LEARNER", "ROLE_TUTOR"))).thenReturn(25);

        var result = service.preview(toRoles("Lịch nghỉ lễ", "Hệ thống nghỉ ngày 1/1.", List.of("ROLE_TUTOR", "ROLE_LEARNER"), List.of("IN_APP"), null, null));

        assertEquals(25, result.get("estimatedRecipients"));
        assertEquals("Học viên, Gia sư", result.get("targetLabel"));
        assertEquals(List.of("Trong ứng dụng"), result.get("channelLabels"));
        assertEquals("Hệ thống", result.get("typeLabel"));
        assertEquals(false, result.get("requiresConfirmation"));
        nothingSaved();
    }

    @Test @DisplayName("UTCID02: Urgent system-wide notification with Email only -> In-app added automatically, confirmation required")
    void utcid02_urgentAddsInApp() {
        as(ADMIN_ACTOR);
        when(dispatches.estimate(any())).thenReturn(7);
        var result = service.preview(urgentToAll(null));
        assertEquals(List.of("Trong ứng dụng", "Email"), result.get("channelLabels"));
        assertEquals("Toàn hệ thống", result.get("targetLabel"));
        assertEquals(true, result.get("requiresConfirmation"));
        assertEquals(7, result.get("estimatedRecipients"));
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID03: Title exactly 150 characters (upper boundary) -> valid")
    void utcid03_title150() {
        as(ADMIN_ACTOR);
        assertEquals(chars(150), service.preview(withText(chars(150), "Nội dung")).get("title"));
    }

    @Test @DisplayName("UTCID04: Title 151 characters (over boundary) -> 400 'Tiêu đề tối đa 150 ký tự.'")
    void utcid04_title151() {
        assertEquals("Tiêu đề tối đa 150 ký tự.", rejected(withText(chars(151), "Nội dung")));
    }

    @Test @DisplayName("UTCID05: Content exactly 10,000 characters (upper boundary) -> valid")
    void utcid05_content10000() {
        as(ADMIN_ACTOR);
        assertEquals(chars(10_000), service.preview(withText("Tiêu đề", chars(10_000))).get("content"));
    }

    @Test @DisplayName("UTCID06: Content 10,001 characters (over boundary) -> 400 'Nội dung tối đa 10.000 ký tự.'")
    void utcid06_content10001() {
        assertEquals("Nội dung tối đa 10.000 ký tự.", rejected(withText("Tiêu đề", chars(10_001))));
    }

    @Test @DisplayName("UTCID07: Scheduled exactly 366 days ahead (upper boundary) -> valid")
    void utcid07_schedule366Days() {
        as(ADMIN_ACTOR);
        var at = NOW.plusDays(366);
        assertEquals(at, service.preview(toTutors(at, null)).get("scheduledAt"));
    }

    @Test @DisplayName("UTCID08: Scheduled more than 366 days ahead (over boundary) -> 400 'Chỉ hẹn giờ trong vòng một năm.'")
    void utcid08_scheduleOverOneYear() {
        assertEquals("Chỉ hẹn giờ trong vòng một năm.", rejected(toTutors(NOW.plusDays(366).plusMinutes(1), null)));
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID09: Title contains only spaces -> 400 'Vui lòng nhập tiêu đề.'")
    void utcid09_blankTitle() {
        assertEquals("Vui lòng nhập tiêu đề.", rejected(withText("   ", "Nội dung")));
    }

    @Test @DisplayName("UTCID10: Title contains a line break (email header injection) -> 400 'Tiêu đề chỉ được một dòng, không xuống dòng.'")
    void utcid10_multiLineTitle() {
        assertEquals("Tiêu đề chỉ được một dòng, không xuống dòng.", rejected(withText("Bảo trì\nBcc: ai@do.invalid", "Nội dung")));
    }

    @Test @DisplayName("UTCID11: No notification category selected -> 400 'Vui lòng chọn nhóm thông báo.'")
    void utcid11_missingType() {
        var request = new BroadcastRequest("Tiêu đề", "Nội dung", null, "ROLES", List.of("ROLE_TUTOR"), List.of("IN_APP"), false, null, null);
        assertEquals("Vui lòng chọn nhóm thông báo.", rejected(request));
    }

    @Test @DisplayName("UTCID12: No target mode selected -> 400 'Vui lòng chọn người nhận.'")
    void utcid12_missingTargetMode() {
        var request = new BroadcastRequest("Tiêu đề", "Nội dung", "SYSTEM", null, List.of("ROLE_TUTOR"), List.of("IN_APP"), false, null, null);
        assertEquals("Vui lòng chọn người nhận.", rejected(request));
    }

    @Test @DisplayName("UTCID13: Target by role but no role selected -> 400 'Vui lòng chọn ít nhất một nhóm người nhận.'")
    void utcid13_noRoles() {
        assertEquals("Vui lòng chọn ít nhất một nhóm người nhận.", rejected(toRoles("Tiêu đề", "Nội dung", List.of(), List.of("IN_APP"), null, null)));
    }

    @Test @DisplayName("UTCID14: Role does not exist ('ROLE_GUEST') -> 400")
    void utcid14_unknownRole() {
        assertEquals(INVALID, rejected(toRoles("Tiêu đề", "Nội dung", List.of("ROLE_GUEST"), List.of("IN_APP"), null, null)));
    }

    @Test @DisplayName("UTCID15: No channel selected -> 400 'Vui lòng chọn ít nhất một kênh gửi.'")
    void utcid15_noChannel() {
        assertEquals("Vui lòng chọn ít nhất một kênh gửi.", rejected(toRoles("Tiêu đề", "Nội dung", List.of("ROLE_TUTOR"), List.of(), null, null)));
    }

    @Test @DisplayName("UTCID16: System-wide but not marked urgent -> 400 'Gửi toàn hệ thống chỉ dùng cho thông báo khẩn.'")
    void utcid16_allButNotUrgent() {
        var request = new BroadcastRequest("Tiêu đề", "Nội dung", "SYSTEM", "ALL", null, List.of("IN_APP"), false, null, null);
        assertEquals("Gửi toàn hệ thống chỉ dùng cho thông báo khẩn.", rejected(request));
    }

    @Test @DisplayName("UTCID17: Urgent but targeted by role -> 400 'Thông báo khẩn phải gửi cho toàn hệ thống.'")
    void utcid17_urgentToRoles() {
        var request = new BroadcastRequest("Tiêu đề", "Nội dung", "SYSTEM", "ROLES", List.of("ROLE_TUTOR"), List.of("IN_APP"), true, null, null);
        assertEquals("Thông báo khẩn phải gửi cho toàn hệ thống.", rejected(request));
    }

    @Test @DisplayName("UTCID18: Urgent and scheduled -> 400 'Thông báo khẩn được gửi ngay, không hẹn giờ.'")
    void utcid18_urgentScheduled() {
        var request = new BroadcastRequest("Tiêu đề", "Nội dung", "SYSTEM", "ALL", null, List.of("IN_APP"), true, NOW.plusHours(1), null);
        assertEquals("Thông báo khẩn được gửi ngay, không hẹn giờ.", rejected(request));
    }

    @Test @DisplayName("UTCID19: Caller is not Admin / Manager -> 403 'Chỉ Quản trị viên và Quản lý được gửi thông báo.'")
    void utcid19_notSender() {
        notSender();
        assertEquals(NOT_SENDER, fails(403, () -> service.preview(toTutors(null, null))).getMessage());
        verify(dispatches, never()).estimate(any());
    }

    @Test @DisplayName("UTCID20: Database error while counting recipients -> 503")
    void utcid20_databaseError() {
        as(ADMIN_ACTOR);
        when(dispatches.estimate(any())).thenThrow(dbDown());
        assertEquals(UNAVAILABLE, fails(503, () -> service.preview(toTutors(null, null))).getMessage());
    }
}
