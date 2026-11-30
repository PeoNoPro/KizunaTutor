package com.kizuna.features.booking.unit;

import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.features.booking.dto.request.RespondConnectionRequestDTO;
import com.kizuna.features.booking.entity.ConnectionRequest;
import com.kizuna.features.booking.entity.ConnectionRequestStatus;
import com.kizuna.features.booking.entity.TrialBooking;
import com.kizuna.features.booking.entity.TrialBookingStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-08 / UC-08.04 Accept, Reschedule và UC-08.05 Decline Connection Request
 * - ConnectionRequestServiceImpl.respond(email, requestId, {ACCEPT | RESCHEDULE + lý do | DECLINE + lý do}).
 * Độ dài ca và số buổi gia sư chốt khi tạo lớp (FE-06), không chọn khi đồng ý.
 */
class ConnectionRespondTest extends ConnectionUnitTestBase {

    private static RespondConnectionRequestDTO accept() {
        return RespondConnectionRequestDTO.builder().action("ACCEPT").message("Hẹn gặp em").build();
    }

    private static RespondConnectionRequestDTO decline(String message) {
        return RespondConnectionRequestDTO.builder().action("DECLINE").message(message).build();
    }

    private static RespondConnectionRequestDTO reschedule(String message) {
        return RespondConnectionRequestDTO.builder().action("RESCHEDULE").message(message).build();
    }

    // ---- UC-08.04 Accept ----

    @Test @DisplayName("UTCID01: Đồng ý -> Accepted, giờ kết thúc từng ca để trống (chốt khi tạo lớp), báo học viên")
    void utcid01_accept() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00", 4, "18:00", 6, "18:00");

        service.respond(TUTOR_EMAIL, REQUEST_ID, accept());

        assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
        assertEquals("Hẹn gặp em", cr.getResponseMessage());
        assertTrue(cr.getSlots().stream().allMatch(s -> s.getEndTime() == null));
        verify(events).publish(contains(":accepted"), eq("CONNECTION"), any(), any(), any(), eq(List.of(learnerUser.getUserId())));
    }

    @Test @DisplayName("UTCID02: Đồng ý -> chỉ hủy buổi học thử còn chờ duyệt, buổi đã đồng ý giữ nguyên")
    void utcid02_cancelsOnlyPendingTrials() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        TrialBooking pending = TrialBooking.builder().bookingId(UUID.randomUUID()).learner(learner).tutor(tutor)
                .scheduledStartTime(OffsetDateTime.now().plusDays(1)).bookingStatus(TrialBookingStatus.PENDING).build();
        TrialBooking confirmed = TrialBooking.builder().bookingId(UUID.randomUUID()).learner(learner).tutor(tutor)
                .scheduledStartTime(OffsetDateTime.now().plusDays(2)).bookingStatus(TrialBookingStatus.CONFIRMED).build();
        when(trials.findByTutorTutorIdAndLearnerLearnerIdAndBookingStatusIn(eq(tutor.getTutorId()), eq(learner.getLearnerId()),
                eq(List.of(TrialBookingStatus.PENDING))))
                .thenReturn(List.of(pending));

        service.respond(TUTOR_EMAIL, REQUEST_ID, accept());

        assertEquals(TrialBookingStatus.CANCELLED, pending.getBookingStatus());
        assertEquals(TrialBookingStatus.CONFIRMED, confirmed.getBookingStatus());
    }

    @Test @DisplayName("UTCID03: Từ chối không có lý do -> 400, yêu cầu vẫn Pending")
    void utcid03_declineWithoutReason() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, decline("  ")));
        assertEquals("Vui lòng nhập lý do từ chối để học viên được biết.", ex.getMessage());
        assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
    }

    @Test @DisplayName("UTCID04: Đề nghị đổi giờ kèm lý do -> RESCHEDULE_REQUESTED, lưu lý do, báo học viên")
    void utcid04_reschedule() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");

        service.respond(TUTOR_EMAIL, REQUEST_ID, reschedule("Tối thứ hai mình bận, em chọn thứ ba nhé"));

        assertEquals(ConnectionRequestStatus.RESCHEDULE_REQUESTED, cr.getStatus());
        assertEquals("Tối thứ hai mình bận, em chọn thứ ba nhé", cr.getResponseMessage());
        assertNotNull(cr.getRespondedAt());
        verify(events).publish(contains(":reschedule"), any(), any(), contains("Lý do: Tối thứ hai mình bận"), any(),
                eq(List.of(learnerUser.getUserId())));
    }

    @Test @DisplayName("UTCID05: Đề nghị đổi giờ không có lý do -> 400, yêu cầu vẫn Pending")
    void utcid05_rescheduleWithoutReason() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, reschedule(null)));
        assertEquals("Vui lòng nhập lý do đề nghị đổi giờ để học viên chọn giờ phù hợp hơn.", ex.getMessage());
        assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
    }

    @Test @DisplayName("UTCID06: Ca 22:30 -> Accepted (độ dài ca chốt khi tạo lớp)")
    void utcid06_lateSlot() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "22:30");
        service.respond(TUTOR_EMAIL, REQUEST_ID, accept());
        assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
    }

    @Test @DisplayName("UTCID07: Ca 23:30 (biên, 30 phút đầu kết thúc 24:00) -> Accepted")
    void utcid07_lastSlotOfDay() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "23:30");
        service.respond(TUTOR_EMAIL, REQUEST_ID, accept());
        assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
    }

    @Test @DisplayName("UTCID08: Hai ca cùng ngày 18:00 và 19:00 -> Accepted (không còn chọn độ dài khi đồng ý)")
    void utcid08_twoSlotsSameDay() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00", 2, "19:00");
        service.respond(TUTOR_EMAIL, REQUEST_ID, accept());
        assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
    }

    @Test @DisplayName("UTCID09: Ca đã được nhận cho học viên khác -> 409, yêu cầu vẫn Pending")
    void utcid09_slotTaken() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        when(slots.existsLockedSlotOverlap(eq(tutor.getTutorId()), eq(REQUEST_ID), eq(2), any(), any())).thenReturn(true);
        var ex = assertThrows(ConflictException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
        assertTrue(ex.getMessage().contains("trùng ca bạn đã nhận cho học viên khác"));
        assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
    }

    @Test @DisplayName("Ca 18:00–19:30 (có giờ kết thúc theo môn) đè một phần lên ca đã nhận -> 409 theo cả khoảng")
    void acceptChecksWholeSession() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        cr.getSlots().get(0).setEndTime(LocalTime.of(19, 30));
        when(slots.existsLockedSlotOverlap(eq(tutor.getTutorId()), eq(REQUEST_ID), eq(2), eq(LocalTime.of(18, 0)), eq(LocalTime.of(19, 30))))
                .thenReturn(true);
        var ex = assertThrows(ConflictException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
        assertTrue(ex.getMessage().startsWith("Ca Thứ hai 18:00–19:30 trùng ca bạn đã nhận"));
        assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
    }

    @Test @DisplayName("UTCID10: Ca trùng buổi học thử (buổi lẻ) gia sư đã nhận với học viên khác -> vẫn đồng ý được, lớp bắt đầu sau buổi đó")
    void utcid10_trialClash() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        when(trials.findLastTrialClashFrom(eq(tutor.getTutorId()), any(), anyInt(), any(), any())).thenReturn("2026-12-07");
        service.respond(TUTOR_EMAIL, REQUEST_ID, accept());
        assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
    }

    @Test @DisplayName("UTCID11: Yêu cầu tạo quá 24 giờ -> 400 đã hết hạn")
    void utcid11_expired() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 25, 2, "18:00");
        var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
        assertEquals("Yêu cầu kết nối này đã hết hạn phản hồi. Học viên có thể gửi lại yêu cầu mới.", ex.getMessage());
    }

    @Test @DisplayName("UTCID12: Đồng ý yêu cầu đã được xử lý -> 400 'Yêu cầu kết nối này đã được xử lý trước đó'")
    void utcid12_acceptHandled() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.ACCEPTED, 2, 2, "18:00");
        var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
        assertEquals("Yêu cầu kết nối này đã được xử lý trước đó", ex.getMessage());
    }

    @Test @DisplayName("UTCID13: Từ chối yêu cầu đã được xử lý -> 400 'Yêu cầu kết nối này đã được xử lý trước đó'")
    void utcid13_declineHandled() {
        asTutor();
        request(ConnectionRequestStatus.ACCEPTED, 2, 2, "18:00");
        var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, decline("No")));
        assertEquals("Yêu cầu kết nối này đã được xử lý trước đó", ex.getMessage());
    }

    @Test @DisplayName("UTCID14: Gia sư hết gói hội viên -> 400 yêu cầu đăng ký / gia hạn gói")
    void utcid14_noMembership() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        when(membership.hasActiveMembership(eq(tutor.getTutorId()), any())).thenReturn(false);
        var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
        assertEquals("Bạn chưa có gói hội viên còn hạn nên chưa thể nhận học viên mới. Vui lòng đăng ký hoặc gia hạn gói.", ex.getMessage());
    }

    @Test @DisplayName("UTCID15: Gia sư xử lý yêu cầu của gia sư khác -> 403")
    void utcid15_otherTutor() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        cr.setTutor(com.kizuna.core.entity.Tutor.builder().tutorId(UUID.randomUUID()).build());
        assertThrows(AccessDeniedException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
    }

    // ---- UC-08.05 Decline ----

    @Test @DisplayName("UTCID16: Từ chối kèm lời nhắn -> Declined, lưu lời nhắn, báo học viên")
    void utcid16_decline() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");

        service.respond(TUTOR_EMAIL, REQUEST_ID, decline("Schedule full"));

        assertEquals(ConnectionRequestStatus.DECLINED, cr.getStatus());
        assertEquals("Schedule full", cr.getResponseMessage());
        assertNotNull(cr.getRespondedAt(), "mốc từ chối dùng cho quy tắc chờ 24 giờ");
        verify(events).publish(contains(":declined"), any(), any(), any(), any(), eq(List.of(learnerUser.getUserId())));
    }

    @Test @DisplayName("UTCID17: Lời nhắn 1000 ký tự (biên) -> hợp lệ")
    void utcid17_message1000() {
        assertFalse(hasError(decline("a".repeat(1000)), "message", "Lời nhắn tối đa 1000 ký tự"));
    }

    @Test @DisplayName("UTCID18: Lời nhắn 1001 ký tự -> 'Lời nhắn tối đa 1000 ký tự'")
    void utcid18_message1001() {
        assertTrue(hasError(decline("a".repeat(1001)), "message", "Lời nhắn tối đa 1000 ký tự"));
    }

    @Test @DisplayName("UTCID19: Hành động không hợp lệ -> 400")
    void utcid19_invalidAction() {
        asTutor();
        request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        var req = RespondConnectionRequestDTO.builder().action("MAYBE").build();
        var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, req));
        assertEquals("Hành động không hợp lệ. Vui lòng chọn đồng ý, đề nghị đổi giờ hoặc từ chối.", ex.getMessage());
    }


    @Test @DisplayName("UTCID20: Gia sư đồng ý khi đang học với học viên này (lớp đang mở / đã kết nối) -> 409, yêu cầu vẫn Pending")
    void utcid20_alreadyConnected() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
        when(requests.existsActiveDirectConnection(learner.getLearnerId(), tutor.getTutorId())).thenReturn(true);
        var ex = assertThrows(ConflictException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
        assertTrue(ex.getMessage().startsWith("Bạn đang kết nối với học viên này"));
        assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
    }
}
