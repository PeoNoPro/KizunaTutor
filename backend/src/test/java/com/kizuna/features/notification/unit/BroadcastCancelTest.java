package com.kizuna.features.notification.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Hủy thông báo đã hẹn giờ - NotificationBroadcastService.cancel(id).
 * Chỉ hủy được khi còn Đã lên lịch và chưa chốt người nhận. Người tạo hủy đợt của mình; Quản trị viên hủy được mọi đợt.
 */
class BroadcastCancelTest extends BroadcastUnitTestBase {
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final String ALREADY_DONE = "Thông báo này đã gửi hoặc đã hủy, không hủy được nữa.";

    private void found(UUID creator, String status) {
        when(dispatches.find(ID)).thenReturn(Optional.of(storedTutors(ID, creator, NOW.plusDays(1), null, status)));
    }

    @Test @DisplayName("UTCID01: Quản lý hủy đợt hẹn giờ do chính mình tạo -> đã hủy, ghi người hủy")
    void utcid01_creatorCancels() {
        as(MANAGER_ACTOR);
        found(MANAGER, "SCHEDULED");
        when(dispatches.cancel(ID, MANAGER)).thenReturn(true);

        var result = service.cancel(ID);

        verify(dispatches).cancel(ID, MANAGER);
        assertEquals("Đã hủy thông báo hẹn giờ. Người nhận sẽ không nhận được thông báo này.", result.get("message"));
    }

    @Test @DisplayName("UTCID02: Quản trị viên hủy đợt do quản lý khác tạo -> đã hủy")
    void utcid02_adminCancelsAnyone() {
        as(ADMIN_ACTOR);
        found(OTHER_MANAGER, "SCHEDULED");
        when(dispatches.cancel(ID, ADMIN)).thenReturn(true);
        service.cancel(ID);
        verify(dispatches).cancel(ID, ADMIN);
    }

    @Test @DisplayName("UTCID03: Quản lý hủy đợt của quản lý khác -> 403 'Bạn chỉ hủy được thông báo do chính mình hẹn giờ.'")
    void utcid03_managerCannotCancelOthers() {
        as(MANAGER_ACTOR);
        found(OTHER_MANAGER, "SCHEDULED");
        assertEquals("Bạn chỉ hủy được thông báo do chính mình hẹn giờ.", fails(403, () -> service.cancel(ID)).getMessage());
        verify(dispatches, never()).cancel(any(), any());
    }

    @Test @DisplayName("UTCID04: Đợt đã gửi xong -> 409 'Thông báo này đã gửi hoặc đã hủy, không hủy được nữa.'")
    void utcid04_alreadySent() {
        as(ADMIN_ACTOR);
        found(ADMIN, "COMPLETED");
        assertEquals(ALREADY_DONE, fails(409, () -> service.cancel(ID)).getMessage());
        verify(dispatches, never()).cancel(any(), any());
    }

    @Test @DisplayName("UTCID05: Đợt đã hủy trước đó -> 409")
    void utcid05_alreadyCancelled() {
        as(ADMIN_ACTOR);
        found(ADMIN, "CANCELLED");
        assertEquals(ALREADY_DONE, fails(409, () -> service.cancel(ID)).getMessage());
        verify(dispatches, never()).cancel(any(), any());
    }

    @Test @DisplayName("UTCID06: Đúng lúc bấm hủy thì đến giờ gửi (tác vụ nền vừa chốt) -> 409 'Thông báo vừa đến giờ gửi nên không hủy được nữa.'")
    void utcid06_dueWhileCancelling() {
        as(ADMIN_ACTOR);
        found(ADMIN, "SCHEDULED");
        when(dispatches.cancel(ID, ADMIN)).thenReturn(false);
        assertEquals("Thông báo vừa đến giờ gửi nên không hủy được nữa.", fails(409, () -> service.cancel(ID)).getMessage());
    }

    @Test @DisplayName("UTCID07: Đợt không tồn tại -> 404")
    void utcid07_missing() {
        as(ADMIN_ACTOR);
        when(dispatches.find(ID)).thenReturn(Optional.empty());
        fails(404, () -> service.cancel(ID));
        verify(dispatches, never()).cancel(any(), any());
    }

    @Test @DisplayName("UTCID08: Thông báo tự động từ nghiệp vụ (không có người tạo) -> 404, không cho hủy")
    void utcid08_eventNotification() {
        as(ADMIN_ACTOR);
        found(null, "SCHEDULED");
        fails(404, () -> service.cancel(ID));
        verify(dispatches, never()).cancel(any(), any());
    }

    @Test @DisplayName("UTCID09: Tài khoản không phải Quản trị viên / Quản lý -> 403")
    void utcid09_notSender() {
        notSender();
        assertEquals(NOT_SENDER, fails(403, () -> service.cancel(ID)).getMessage());
        verify(dispatches, never()).find(any());
    }
}
