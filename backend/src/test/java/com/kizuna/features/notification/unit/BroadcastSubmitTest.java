package com.kizuna.features.notification.unit;

import com.kizuna.features.notification.repository.NotificationDispatchRepository.Dispatch;
import com.kizuna.features.notification.repository.NotificationDispatchRepository.NewDispatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Xác nhận gửi thông báo nhóm - NotificationBroadcastService.submit(BroadcastRequest).
 * Gửi ngay: tạo đợt QUEUED rồi chốt người nhận ngay. Hẹn giờ: tạo đợt SCHEDULED, chưa chốt.
 * Mã thao tác (submissionKey) chống gửi trùng: cùng mã + cùng nội dung trả lại đợt cũ; cùng mã khác nội dung thì 409.
 */
class BroadcastSubmitTest extends BroadcastUnitTestBase {
    private static final UUID KEY = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    /** Lần tra mã đầu chưa có; sau khi tạo thì trả đợt vừa lưu (id lấy từ bản được insert). */
    private void firstTime(OffsetDateTime at, String status) {
        var saved = new AtomicReference<NewDispatch>();
        when(dispatches.insert(any())).thenAnswer(call -> { saved.set(call.getArgument(0)); return true; });
        when(dispatches.bySubmission(any(), eq(KEY))).thenAnswer(call -> Optional.ofNullable(saved.get())
                .map(d -> storedTutors(d.id(), d.creatorId(), at, null, status)));
        // Sau khi chốt người nhận: đợt chuyển sang Đang gửi, có số người nhận thật.
        when(dispatches.find(any())).thenAnswer(call -> Optional.ofNullable(saved.get())
                .map(d -> storedTutors(d.id(), d.creatorId(), at, NOW, "SENDING")));
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Send now to Tutors -> Queued dispatch created, recipients frozen at once, in-app copy available")
    void utcid01_sendNow() {
        as(ADMIN_ACTOR);
        firstTime(null, "QUEUED");

        var result = service.submit(toTutors(null, KEY));

        verify(dispatches).insert(argThat(d -> "QUEUED".equals(d.status()) && d.submissionKey().equals(KEY) && d.creatorId().equals(ADMIN)));
        verify(dispatches).freeze(any(UUID.class));
        assertEquals("Đang gửi", result.get("statusLabel"));
        assertEquals(3, result.get("recipientCount"));
        assertTrue(result.get("message").toString().startsWith("Đã ghi nhận thông báo."));
    }

    @Test @DisplayName("UTCID02: Scheduled for tomorrow -> Scheduled dispatch created, recipients not frozen yet")
    void utcid02_schedule() {
        as(MANAGER_ACTOR);
        var at = NOW.plusDays(1);
        firstTime(at, "SCHEDULED");

        var result = service.submit(toTutors(at, KEY));

        verify(dispatches).insert(argThat(d -> "SCHEDULED".equals(d.status())));
        verify(dispatches, never()).freeze(any());
        assertEquals("Đã lên lịch", result.get("statusLabel"));
        assertEquals("Đã lên lịch gửi thông báo.", result.get("message"));
    }

    @Test @DisplayName("UTCID03: Submit clicked twice with the same key and content -> the same dispatch returned, nothing new created")
    void utcid03_repeatSameKey() {
        as(ADMIN_ACTOR);
        var at = NOW.plusDays(1);
        var id = UUID.randomUUID();
        when(dispatches.bySubmission(ADMIN, KEY)).thenReturn(Optional.of(storedTutors(id, ADMIN, at, null, "SCHEDULED")));

        var result = service.submit(toTutors(at, KEY));

        assertEquals(id, result.get("broadcastId"));
        nothingSaved();
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID04: Scheduled exactly now (boundary) -> 400 'Thời điểm hẹn phải ở tương lai.'")
    void utcid04_scheduleAtNow() {
        as(ADMIN_ACTOR);
        assertEquals("Thời điểm hẹn phải ở tương lai.", fails(400, () -> service.submit(toTutors(NOW, KEY))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID05: Scheduled 1 minute from now (just above boundary) -> Scheduled dispatch created")
    void utcid05_scheduleOneMinuteLater() {
        as(ADMIN_ACTOR);
        var at = NOW.plusMinutes(1);
        firstTime(at, "SCHEDULED");
        service.submit(toTutors(at, KEY));
        verify(dispatches).insert(argThat(d -> "SCHEDULED".equals(d.status())));
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID06: Scheduled in the past -> 400, no dispatch created")
    void utcid06_schedulePast() {
        as(ADMIN_ACTOR);
        fails(400, () -> service.submit(toTutors(NOW.minusMinutes(1), KEY)));
        nothingSaved();
    }

    @Test @DisplayName("UTCID07: Same submission key with different content -> 409 'Yêu cầu gửi này đã được ghi nhận với nội dung khác…'")
    void utcid07_sameKeyDifferentContent() {
        as(ADMIN_ACTOR);
        var other = new Dispatch(UUID.randomUUID(), ADMIN, "Quản trị viên", "SYSTEM", "Tiêu đề khác", "Hệ thống bảo trì lúc 22 giờ.", false, "ROLES",
                List.of("ROLE_TUTOR"), List.of("IN_APP"), null, NOW, NOW, 3, 3, "COMPLETED");
        when(dispatches.bySubmission(ADMIN, KEY)).thenReturn(Optional.of(other));
        assertEquals("Yêu cầu gửi này đã được ghi nhận với nội dung khác. Vui lòng tải lại trang trước khi gửi.",
                fails(409, () -> service.submit(toTutors(null, KEY))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: No submission key -> 400")
    void utcid08_missingKey() {
        as(ADMIN_ACTOR);
        assertEquals(INVALID, fails(400, () -> service.submit(toTutors(null, null))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID09: Invalid content (title with a line break) -> 400, no dispatch created")
    void utcid09_invalidContent() {
        as(ADMIN_ACTOR);
        var request = toRoles("Bảo trì\nBcc: ai@do.invalid", "Nội dung", List.of("ROLE_TUTOR"), List.of("EMAIL"), null, KEY);
        fails(400, () -> service.submit(request));
        nothingSaved();
    }

    @Test @DisplayName("UTCID10: Caller is not Admin / Manager -> 403")
    void utcid10_notSender() {
        notSender();
        assertEquals(NOT_SENDER, fails(403, () -> service.submit(toTutors(null, KEY))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID11: Database error while saving the dispatch -> 503")
    void utcid11_databaseError() {
        as(ADMIN_ACTOR);
        when(dispatches.bySubmission(ADMIN, KEY)).thenReturn(Optional.empty());
        when(dispatches.insert(any())).thenThrow(dbDown());
        assertEquals(UNAVAILABLE, fails(503, () -> service.submit(toTutors(null, KEY))).getMessage());
        verify(dispatches, never()).freeze(any());
    }
}
