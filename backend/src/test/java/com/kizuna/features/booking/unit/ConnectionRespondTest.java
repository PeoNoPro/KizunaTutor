package com.kizuna.features.booking.unit;

import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.features.booking.dto.request.RespondConnectionRequestDTO;
import com.kizuna.features.booking.entity.ConnectionRequest;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.features.booking.entity.ConnectionRequestSlot;
import com.kizuna.features.booking.entity.ConnectionRequestStatus;
import com.kizuna.features.booking.entity.ConnectionRequestType;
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

    // ---- Lịch học viên: gia sư đồng ý trước thì được ----

    /** Yêu cầu kết nối ĐANG CHờ của cùng học viên gửi một gia sư khác, một ca (thứ, bắt đầu, kết thúc). */
    private ConnectionRequest pendingToOtherTutor(String tutorName, int dow, String start, String end) {
        User u = User.builder().userId(UUID.randomUUID()).fullName(tutorName).build();
        Tutor other = Tutor.builder().tutorId(UUID.randomUUID()).user(u).build();
        ConnectionRequest cr = ConnectionRequest.builder().requestId(UUID.randomUUID()).learner(learner).tutor(other)
                .requestType(ConnectionRequestType.DIRECT).status(ConnectionRequestStatus.PENDING).build();
        cr.getSlots().add(ConnectionRequestSlot.builder().connectionRequest(cr).dayOfWeek(dow)
                .startTime(LocalTime.parse(start)).endTime(LocalTime.parse(end)).build());
        return cr;
    }

    /** Buổi học thử của cùng học viên với gia sư khác vào Thứ ba tuần sau lúc `hhmm` (giờ Việt Nam). */
    private TrialBooking trialWithOtherTutor(String tutorName, String hhmm, TrialBookingStatus status) {
        User u = User.builder().userId(UUID.randomUUID()).fullName(tutorName).build();
        Tutor other = Tutor.builder().tutorId(UUID.randomUUID()).user(u).build();
        OffsetDateTime start = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.TUESDAY))
                .atTime(LocalTime.parse(hhmm)).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toOffsetDateTime();
        ConnectionRequest trialCr = ConnectionRequest.builder().requestId(UUID.randomUUID()).learner(learner).tutor(other)
                .requestType(ConnectionRequestType.TRIAL).status(ConnectionRequestStatus.PENDING).build();
        return TrialBooking.builder().bookingId(UUID.randomUUID()).learner(learner).tutor(other).connectionRequest(trialCr)
                .scheduledStartTime(start).scheduledEndTime(start.plusMinutes(30)).bookingStatus(status).build();
    }

    @Test @DisplayName("UTCID01: Lịch học viên - Test 9: A đồng ý Thứ ba 10:00–11:30 -> yêu cầu gửi B trùng giờ và học thử đang chờ trùng giờ tự hủy, "
            + "báo B và gia sư học thử; yêu cầu khác giờ giữ nguyên; học viên nhận một thông báo gộp")
    void utcid01_acceptCancelsOverlappingPendingOfLearner() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 3, "10:00");
        cr.getSlots().get(0).setEndTime(LocalTime.of(11, 30));
        ConnectionRequest toB = pendingToOtherTutor("Gia Su B", 3, "10:30", "12:00");
        ConnectionRequest toD = pendingToOtherTutor("Gia Su D", 4, "10:00", "11:30");
        TrialBooking pendingTrial = trialWithOtherTutor("Gia Su X", "10:15", TrialBookingStatus.PENDING);
        when(requests.findByLearnerLearnerIdAndRequestTypeAndStatus(learner.getLearnerId(), ConnectionRequestType.DIRECT,
                ConnectionRequestStatus.PENDING)).thenReturn(List.of(cr, toB, toD));
        when(trials.findByLearnerLearnerIdAndBookingStatusIn(learner.getLearnerId(), List.of(TrialBookingStatus.PENDING)))
                .thenReturn(List.of(pendingTrial));

        service.respond(TUTOR_EMAIL, REQUEST_ID, accept());

        assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
        assertEquals(ConnectionRequestStatus.CANCELLED, toB.getStatus());
        assertEquals(ConnectionRequestStatus.PENDING, toD.getStatus(), "khác thứ thì giữ nguyên");
        assertEquals(TrialBookingStatus.CANCELLED, pendingTrial.getBookingStatus());
        verify(events).publish(eq("connection:" + toB.getRequestId() + ":auto-cancelled"), eq("CONNECTION"), any(),
                contains("Khung giờ này của bạn đã trống lại."), any(), eq(List.of(toB.getTutor().getUser().getUserId())));
        verify(events).publish(eq("trial:" + pendingTrial.getBookingId() + ":auto-cancelled"), eq("TRIAL"), any(),
                contains("Khung giờ này của bạn đã trống lại."), any(), eq(List.of(pendingTrial.getTutor().getUser().getUserId())));
        verify(events).publish(contains(":auto-cancel-summary"), eq("CONNECTION"), any(),
                argThat((String s) -> s.startsWith("Gia sư Gia Su A đã nhận bạn ca Thứ ba 10:00–11:30. Yêu cầu gửi gia sư Gia Su B")
                        && s.contains("buổi học thử với gia sư Gia Su X lúc 10:15")
                        && s.endsWith("cùng giờ đã tự hủy.")),
                any(), eq(List.of(learnerUser.getUserId())));
    }

    @Test @DisplayName("UTCID02: Đồng ý -> chỉ hủy học thử đang chờ; học thử đã chốt giữ nguyên")
    void utcid02_acceptCancelsOnlyPendingTrials() {
        // Lịch học viên: học thử ĐÃ CHỐT với gia sư khác được giữ khi gia sư đồng ý kết nối (chỉ hủy học thử đang chờ)
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 3, "10:00");
            cr.getSlots().get(0).setEndTime(LocalTime.of(11, 30));
            TrialBooking confirmed = trialWithOtherTutor("Gia Su X", "10:00", TrialBookingStatus.CONFIRMED);

            service.respond(TUTOR_EMAIL, REQUEST_ID, accept());

            assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
            verify(trials).findByLearnerLearnerIdAndBookingStatusIn(learner.getLearnerId(), List.of(TrialBookingStatus.PENDING));
            assertEquals(TrialBookingStatus.CONFIRMED, confirmed.getBookingStatus());
            verify(events, never()).publish(contains(":auto-cancel-summary"), any(), any(), any(), any(), any());
        }
        // Đồng ý -> chỉ hủy buổi học thử còn chờ duyệt, buổi đã đồng ý giữ nguyên
        {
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
    }

    @Test @DisplayName("UTCID03: Ca gia sư / học viên đã bận, hoặc đang kết nối với nhau -> 409, vẫn Pending")
    void utcid03_acceptConflicts() {
        // Ca 18:00–19:30 (có giờ kết thúc theo môn) đè một phần lên ca đã nhận -> 409 theo cả khoảng
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
            cr.getSlots().get(0).setEndTime(LocalTime.of(19, 30));
            when(slots.existsLockedSlotOverlap(eq(tutor.getTutorId()), eq(REQUEST_ID), eq(2), eq(LocalTime.of(18, 0)), eq(LocalTime.of(19, 30))))
                    .thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
            assertTrue(ex.getMessage().startsWith("Ca Thứ hai 18:00–19:30 trùng ca bạn đã nhận"));
            assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
        }
        // Ca đã được nhận cho học viên khác -> 409, yêu cầu vẫn Pending
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
            when(slots.existsLockedSlotOverlap(eq(tutor.getTutorId()), eq(REQUEST_ID), eq(2), any(), any())).thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
            assertTrue(ex.getMessage().contains("trùng ca bạn đã nhận cho học viên khác"));
            assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
        }
        // Lịch học viên - Test 10: học viên vừa được gia sư khác nhận cùng giờ -> gia sư bấm đồng ý bị chặn 409, vẫn Pending
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 3, "10:00");
            cr.getSlots().get(0).setEndTime(LocalTime.of(11, 30));
            when(slots.existsLearnerHeldSlotOverlap(learner.getLearnerId(), tutor.getTutorId(), REQUEST_ID, 3,
                    LocalTime.of(10, 0), LocalTime.of(11, 30))).thenReturn(true);

            var ex = assertThrows(ConflictException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
            assertEquals("Ca Thứ ba 10:00–11:30 trùng ca học viên đã kết nối với gia sư khác. Hãy từ chối và đề nghị học viên chọn ca khác.",
                    ex.getMessage());
            assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
        }
        // Gia sư đồng ý khi đang học với học viên này (lớp đang mở / đã kết nối) -> 409, yêu cầu vẫn Pending
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
            when(requests.existsActiveDirectConnection(learner.getLearnerId(), tutor.getTutorId())).thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
            assertTrue(ex.getMessage().startsWith("Bạn đang kết nối với học viên này"));
            assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
        }
    }

    // ---- UC-08.04 Accept ----

    @Test @DisplayName("UTCID04: Đồng ý -> Accepted, giờ kết thúc từng ca để trống (chốt khi tạo lớp), báo học viên")
    void utcid04_accept() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00", 4, "18:00", 6, "18:00");

        service.respond(TUTOR_EMAIL, REQUEST_ID, accept());

        assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
        assertEquals("Hẹn gặp em", cr.getResponseMessage());
        assertTrue(cr.getSlots().stream().allMatch(s -> s.getEndTime() == null));
        verify(requests).completeOtherAcceptedOfPair(cr.getLearner().getLearnerId(), cr.getTutor().getTutorId(), cr.getRequestId());
        verify(events).publish(contains(":accepted"), eq("CONNECTION"), any(), any(), any(), eq(List.of(learnerUser.getUserId())));
    }

    @Test @DisplayName("UTCID05: Thiếu lý do từ chối / đổi giờ, hành động lạ -> 400, vẫn Pending; lời nhắn tối đa 1000 ký tự")
    void utcid05_invalidResponse() {
        // Từ chối không có lý do -> 400, yêu cầu vẫn Pending
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
            var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, decline("  ")));
            assertEquals("Vui lòng nhập lý do từ chối để học viên được biết.", ex.getMessage());
            assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
        }
        // Đề nghị đổi giờ không có lý do -> 400, yêu cầu vẫn Pending
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
            var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, reschedule(null)));
            assertEquals("Vui lòng nhập lý do đề nghị đổi giờ để học viên chọn giờ phù hợp hơn.", ex.getMessage());
            assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
        }
        // Hành động không hợp lệ -> 400
        {
            asTutor();
            request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
            var req = RespondConnectionRequestDTO.builder().action("MAYBE").build();
            var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, req));
            assertEquals("Hành động không hợp lệ. Vui lòng chọn đồng ý, đề nghị đổi giờ hoặc từ chối.", ex.getMessage());
        }
        // Lời nhắn 1000 ký tự (biên) -> hợp lệ
        {
            assertFalse(hasError(decline("a".repeat(1000)), "message", "Lời nhắn tối đa 1000 ký tự"));
        }
        // Lời nhắn 1001 ký tự -> 'Lời nhắn tối đa 1000 ký tự'
        {
            assertTrue(hasError(decline("a".repeat(1001)), "message", "Lời nhắn tối đa 1000 ký tự"));
        }
    }

    @Test @DisplayName("UTCID06: Đề nghị đổi giờ kèm lý do -> RESCHEDULE_REQUESTED, lưu lý do, báo học viên")
    void utcid06_reschedule() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");

        service.respond(TUTOR_EMAIL, REQUEST_ID, reschedule("Tối thứ hai mình bận, em chọn thứ ba nhé"));

        assertEquals(ConnectionRequestStatus.RESCHEDULE_REQUESTED, cr.getStatus());
        assertEquals("Tối thứ hai mình bận, em chọn thứ ba nhé", cr.getResponseMessage());
        assertNotNull(cr.getRespondedAt());
        verify(events).publish(contains(":reschedule"), any(), any(), contains("Lý do: Tối thứ hai mình bận"), any(),
                eq(List.of(learnerUser.getUserId())));
    }

    @Test @DisplayName("UTCID07: Ca muộn 22:30 / 23:30, hai ca cùng ngày, ca trùng buổi học thử lẻ -> Accepted")
    void utcid07_acceptEdgeSlots() {
        // Ca 22:30 -> Accepted (độ dài ca chốt khi tạo lớp)
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "22:30");
            service.respond(TUTOR_EMAIL, REQUEST_ID, accept());
            assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
        }
        // Ca 23:30 (biên, 30 phút đầu kết thúc 24:00) -> Accepted
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "23:30");
            service.respond(TUTOR_EMAIL, REQUEST_ID, accept());
            assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
        }
        // Hai ca cùng ngày 18:00 và 19:00 -> Accepted (không còn chọn độ dài khi đồng ý)
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00", 2, "19:00");
            service.respond(TUTOR_EMAIL, REQUEST_ID, accept());
            assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
        }
        // Ca trùng buổi học thử (buổi lẻ) gia sư đã nhận với học viên khác -> vẫn đồng ý được, lớp bắt đầu sau buổi đó
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
            when(trials.findLastTrialClashFrom(eq(tutor.getTutorId()), any(), anyInt(), any(), any())).thenReturn("2026-12-07");
            service.respond(TUTOR_EMAIL, REQUEST_ID, accept());
            assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
        }
    }

    @Test @DisplayName("UTCID08: Yêu cầu quá 24 giờ hoặc đã được xử lý -> 400")
    void utcid08_notRespondable() {
        // Yêu cầu tạo quá 24 giờ -> 400 đã hết hạn
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 25, 2, "18:00");
            var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
            assertEquals("Yêu cầu kết nối này đã hết hạn phản hồi. Học viên có thể gửi lại yêu cầu mới.", ex.getMessage());
        }
        // Đồng ý yêu cầu đã được xử lý -> 400 'Yêu cầu kết nối này đã được xử lý trước đó'
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.ACCEPTED, 2, 2, "18:00");
            var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
            assertEquals("Yêu cầu kết nối này đã được xử lý trước đó", ex.getMessage());
        }
        // Từ chối yêu cầu đã được xử lý -> 400 'Yêu cầu kết nối này đã được xử lý trước đó'
        {
            asTutor();
            request(ConnectionRequestStatus.ACCEPTED, 2, 2, "18:00");
            var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, decline("No")));
            assertEquals("Yêu cầu kết nối này đã được xử lý trước đó", ex.getMessage());
        }
    }

    @Test @DisplayName("UTCID09: Yêu cầu của gia sư khác -> 403; gia sư hết gói hội viên -> 400")
    void utcid09_noPermission() {
        // Gia sư xử lý yêu cầu của gia sư khác -> 403
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
            cr.setTutor(com.kizuna.core.entity.Tutor.builder().tutorId(UUID.randomUUID()).build());
            assertThrows(AccessDeniedException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
        }
        // Gia sư hết gói hội viên -> 400 yêu cầu đăng ký / gia hạn gói
        {
            asTutor();
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");
            when(membership.hasActiveMembership(eq(tutor.getTutorId()), any())).thenReturn(false);
            var ex = assertThrows(BadRequestException.class, () -> service.respond(TUTOR_EMAIL, REQUEST_ID, accept()));
            assertEquals("Bạn chưa có gói hội viên còn hạn nên chưa thể nhận học viên mới. Vui lòng đăng ký hoặc gia hạn gói.", ex.getMessage());
        }
    }

    // ---- UC-08.05 Decline ----

    @Test @DisplayName("UTCID10: Từ chối kèm lời nhắn -> Declined, lưu lời nhắn, báo học viên")
    void utcid10_decline() {
        asTutor();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 2, 2, "18:00");

        service.respond(TUTOR_EMAIL, REQUEST_ID, decline("Schedule full"));

        assertEquals(ConnectionRequestStatus.DECLINED, cr.getStatus());
        assertEquals("Schedule full", cr.getResponseMessage());
        assertNotNull(cr.getRespondedAt(), "mốc từ chối dùng cho quy tắc chờ 24 giờ");
        verify(events).publish(contains(":declined"), any(), any(), any(), any(), eq(List.of(learnerUser.getUserId())));
    }

}
