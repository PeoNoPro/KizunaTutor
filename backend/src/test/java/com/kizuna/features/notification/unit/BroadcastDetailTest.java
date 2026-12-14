package com.kizuna.features.notification.unit;

import com.kizuna.features.notification.repository.NotificationDispatchRepository.Dispatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Chi tiết một đợt gửi thông báo nhóm - NotificationBroadcastService.detail(id). (spec 012 FR-011, FR-013)
 * Kết quả tính riêng từng kênh: thành công (trong ứng dụng đã có / email được nhận gửi), đang chờ (chờ + đang gửi),
 * thất bại, bỏ qua, chưa xác định; tổng = cộng mọi trạng thái. Thông báo tự động (không có người tạo) không xem ở đây.
 */
class BroadcastDetailTest extends BroadcastUnitTestBase {
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-0000000000d1");

    private static Dispatch bothChannels(UUID creator) {
        return new Dispatch(ID, creator, "Quản trị viên", "SYSTEM", "Bảo trì hệ thống", "Hệ thống bảo trì lúc 22 giờ.", false, "ROLES",
                List.of("ROLE_TUTOR"), List.of("IN_APP", "EMAIL"), null, NOW, NOW, 8, 8, "PARTIAL");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> channel(Map<String, Object> detail, int index) {
        return ((List<Map<String, Object>>) detail.get("channels")).get(index);
    }

    @Test @DisplayName("UTCID01: Đợt gửi 2 kênh có đủ loại kết quả -> cộng đúng thành công / đang chờ / thất bại / bỏ qua / chưa xác định từng kênh")
    void utcid01_countsPerChannel() {
        as(ADMIN_ACTOR);
        when(dispatches.find(ID)).thenReturn(Optional.of(bothChannels(ADMIN)));
        when(dispatches.counts(ID)).thenReturn(Map.of(
                "IN_APP", Map.of("IN_APP_AVAILABLE", 7L, "SKIPPED", 1L),
                "EMAIL", Map.of("EMAIL_ACCEPTED", 3L, "PENDING", 1L, "SENDING", 1L, "FAILED", 2L, "UNKNOWN", 1L)));

        var detail = service.detail(ID);

        var inApp = channel(detail, 0);
        assertEquals("Trong ứng dụng", inApp.get("channelLabel"));
        assertEquals(7L, inApp.get("success")); assertEquals(1L, inApp.get("skipped")); assertEquals(8L, inApp.get("total"));
        var email = channel(detail, 1);
        assertEquals(3L, email.get("success")); assertEquals(2L, email.get("pending")); assertEquals(2L, email.get("failed"));
        assertEquals(1L, email.get("unknown")); assertEquals(8L, email.get("total"));
        assertEquals("Hoàn tất một phần", detail.get("statusLabel"));
        assertEquals("Hệ thống bảo trì lúc 22 giờ.", detail.get("content"));
    }

    @Test @DisplayName("UTCID02: Đợt hẹn giờ chưa đến giờ (chưa có kết quả nào) -> mọi số đếm bằng 0")
    void utcid02_noResultsYet() {
        as(MANAGER_ACTOR);
        when(dispatches.find(ID)).thenReturn(Optional.of(storedTutors(ID, MANAGER, NOW.plusDays(1), null, "SCHEDULED")));
        when(dispatches.counts(ID)).thenReturn(Map.of());
        var row = channel(service.detail(ID), 0);
        assertEquals(0L, row.get("success")); assertEquals(0L, row.get("total"));
    }

    @Test @DisplayName("UTCID03: Quản lý xem đợt do chính mình hẹn giờ -> có cờ được hủy")
    void utcid03_ownScheduledCanCancel() {
        as(MANAGER_ACTOR);
        when(dispatches.find(ID)).thenReturn(Optional.of(storedTutors(ID, MANAGER, NOW.plusDays(1), null, "SCHEDULED")));
        when(dispatches.counts(ID)).thenReturn(Map.of());
        assertEquals(true, service.detail(ID).get("canCancel"));
    }

    @Test @DisplayName("UTCID04: Thông báo tự động từ nghiệp vụ (không có người tạo) -> 404")
    void utcid04_eventNotification() {
        as(ADMIN_ACTOR);
        when(dispatches.find(ID)).thenReturn(Optional.of(bothChannels(null)));
        fails(404, () -> service.detail(ID));
        verify(dispatches, never()).counts(any());
    }

    @Test @DisplayName("UTCID05: Đợt gửi không tồn tại -> 404")
    void utcid05_missing() {
        as(ADMIN_ACTOR);
        when(dispatches.find(ID)).thenReturn(Optional.empty());
        fails(404, () -> service.detail(ID));
    }

    @Test @DisplayName("UTCID06: Tài khoản không phải Quản trị viên / Quản lý -> 403")
    void utcid06_notSender() {
        notSender();
        assertEquals(NOT_SENDER, fails(403, () -> service.detail(ID)).getMessage());
        verify(dispatches, never()).find(any());
    }

    @Test @DisplayName("UTCID07: Cơ sở dữ liệu lỗi -> 503")
    void utcid07_databaseError() {
        as(ADMIN_ACTOR);
        when(dispatches.find(ID)).thenThrow(dbDown());
        assertEquals(UNAVAILABLE, fails(503, () -> service.detail(ID)).getMessage());
    }
}
