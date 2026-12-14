package com.kizuna.features.booking.unit;

import com.kizuna.features.verification.entity.TutorVerificationStatus;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.features.booking.dto.request.CreateTrialBookingRequestDTO;
import com.kizuna.features.booking.entity.ConnectionRequest;
import com.kizuna.features.booking.entity.ConnectionRequestStatus;
import com.kizuna.features.booking.entity.ConnectionRequestType;
import com.kizuna.features.booking.entity.TrialBooking;
import com.kizuna.features.booking.entity.TrialBookingHistory;
import com.kizuna.features.booking.entity.TrialBookingStatus;
import com.kizuna.features.booking.service.BookingLimits;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.BusyIndex;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.BusyKind;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.DatedBusy;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.WeeklyBusy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-07 / UC-07.01 Book Trial Lesson và UC-07.02 Propose Trial Lesson Outside Availability
 * - TrialBookingServiceImpl.createTrialBooking(email, request).
 */
class TrialBookCreateTest extends TrialUnitTestBase {
    private static final OffsetDateTime START = OffsetDateTime.now().plusDays(2).withNano(0);

    private CreateTrialBookingRequestDTO request(OffsetDateTime start) {
        return CreateTrialBookingRequestDTO.builder().tutorId(tutor.getTutorId()).scheduledStartTime(start)
                .learningGoals("Pass N3").initialMessage("Hello").contactEmail(LEARNER_EMAIL).contactPhone("0912345678")
                .shareContact(true).build();
    }

    private void ready() {
        asLearner();
        when(tutors.findById(tutor.getTutorId())).thenReturn(Optional.of(tutor));
    }

    private void assertNothingSaved() {
        verify(bookings, never()).save(any());
        verify(connections, never()).save(any());
    }

    @Test @DisplayName("UTCID01: Đặt học thử hợp lệ -> buổi Pending 30 phút online, có yêu cầu kết nối, lịch sử, báo gia sư")
    void utcid01_validBooking() {
        ready();

        var dto = service.createTrialBooking(LEARNER_EMAIL, request(START));

        ArgumentCaptor<TrialBooking> saved = ArgumentCaptor.forClass(TrialBooking.class);
        verify(bookings).save(saved.capture());
        TrialBooking b = saved.getValue();
        assertEquals(TrialBookingStatus.PENDING, b.getBookingStatus());
        assertEquals("ONLINE", b.getLearningMode());
        assertEquals(30, Duration.between(b.getScheduledStartTime(), b.getScheduledEndTime()).toMinutes());
        assertFalse(b.getOffSchedule());
        assertEquals(ConnectionRequestStatus.PENDING, b.getConnectionRequest().getStatus());
        assertEquals("0912345678", b.getConnectionRequest().getContactPhone());
        verify(history).save(argThat((TrialBookingHistory h) -> h.getNewStatus() == TrialBookingStatus.PENDING));
        verify(events).publish(contains(":created"), eq("TRIAL"), any(), any(), any(), eq(List.of(tutorUser.getUserId())));
        assertNotNull(dto.getBookingId());
    }

    @Test @DisplayName("UTCID02: Sai thời lượng / chưa đồng ý chia sẻ / SĐT, email sai / giờ quá khứ -> 400, không lưu")
    void utcid02_invalidForm() {
        // Thời lượng khác 30 phút -> 400 'Thời lượng buổi học thử là 30 phút'
        {
            ready();
            CreateTrialBookingRequestDTO req = request(START);
            req.setDurationMinutes(60);
            var ex = assertThrows(BadRequestException.class, () -> service.createTrialBooking(LEARNER_EMAIL, req));
            assertEquals("Thời lượng buổi học thử là 30 phút", ex.getMessage());
            assertNothingSaved();
        }
        // Chưa đồng ý chia sẻ liên hệ -> 400 yêu cầu đồng ý
        {
            ready();
            CreateTrialBookingRequestDTO req = request(START);
            req.setShareContact(false);
            var ex = assertThrows(BadRequestException.class, () -> service.createTrialBooking(LEARNER_EMAIL, req));
            assertTrue(ex.getMessage().startsWith("Vui lòng đồng ý chia sẻ hồ sơ"));
            verify(bookings, never()).save(any());
        }
        // Số điện thoại liên hệ sai -> 400 'Số điện thoại không hợp lệ...'
        {
            ready();
            CreateTrialBookingRequestDTO req = request(START);
            req.setContactPhone("12345");
            var ex = assertThrows(BadRequestException.class, () -> service.createTrialBooking(LEARNER_EMAIL, req));
            assertEquals("Số điện thoại không hợp lệ. Vui lòng nhập 10 số, bắt đầu bằng 0.", ex.getMessage());
        }
        // Email liên hệ sai -> 400 'Email liên hệ không hợp lệ.'
        {
            ready();
            CreateTrialBookingRequestDTO req = request(START);
            req.setContactEmail("abc");
            var ex = assertThrows(BadRequestException.class, () -> service.createTrialBooking(LEARNER_EMAIL, req));
            assertEquals("Email liên hệ không hợp lệ.", ex.getMessage());
        }
        // Giờ bắt đầu trong quá khứ -> 400 'Thời gian bắt đầu học phải ở tương lai'
        {
            ready();
            var ex = assertThrows(BadRequestException.class,
                    () -> service.createTrialBooking(LEARNER_EMAIL, request(OffsetDateTime.now().minusHours(1))));
            assertEquals("Thời gian bắt đầu học phải ở tương lai", ex.getMessage());
            assertNothingSaved();
        }
    }

    @Test @DisplayName("UTCID03: Đang chờ duyệt kết nối hoặc đang có buổi học thử mở với gia sư -> 409")
    void utcid03_openRequestExists() {
        // Đang chờ gia sư duyệt yêu cầu kết nối -> không đặt học thử được (409)
        {
            ready();
            when(connections.existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(learner.getLearnerId(), tutor.getTutorId(),
                    ConnectionRequestType.DIRECT, ConnectionRequestStatus.PENDING)).thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Bạn đang chờ gia sư này duyệt yêu cầu kết nối"));
            assertNothingSaved();
        }
        // Đã có buổi học thử đang mở với gia sư này -> 409
        {
            ready();
            when(bookings.existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusIn(eq(learner.getLearnerId()), eq(tutor.getTutorId()), any()))
                    .thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Bạn đang có một yêu cầu học thử với gia sư này."));
            assertNothingSaved();
        }
    }

    @Test @DisplayName("UTCID04: Đã hủy buổi gia sư nhận / từng học lớp / đã kết nối / đã học thử với gia sư -> 409 đúng lý do")
    void utcid04_trialAlreadyUsed() {
        // Học viên từng tự hủy buổi học thử gia sư này đã nhận -> đã dùng lượt, 409
        {
            ready();
            when(history.existsLearnerCancelAfterAccepted(learner.getLearnerId(), tutor.getTutorId(), TrialBookingStatus.CANCELLED,
                    List.of(TrialBookingStatus.CONFIRMED, TrialBookingStatus.RESCHEDULED))).thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Bạn đã hủy buổi học thử gia sư này đã nhận"));
            assertNothingSaved();
        }
        // Kết nối đã hủy nhưng từng học lớp chính thức với gia sư -> 409
        {
            ready();
            when(connections.hasStudiedWith(learner.getLearnerId(), tutor.getTutorId())).thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Bạn đã học với gia sư này"));
            assertNothingSaved();
        }
        // Cặp học viên - gia sư đã (hoặc từng) có kết nối Accepted -> 409, không cho học thử
        {
            ready();
            when(connections.existsByLearnerLearnerIdAndTutorTutorIdAndStatus(learner.getLearnerId(), tutor.getTutorId(),
                    ConnectionRequestStatus.ACCEPTED)).thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Bạn đã kết nối với gia sư này"));
            assertNothingSaved();
        }
        // Đã từng học thử xong với gia sư này -> 409, hướng dẫn gửi yêu cầu kết nối
        {
            ready();
            when(bookings.existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusIn(learner.getLearnerId(), tutor.getTutorId(),
                    List.of(TrialBookingStatus.COMPLETED))).thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Bạn đã học thử với gia sư này rồi"));
            assertNothingSaved();
        }
    }

    @Test @DisplayName("UTCID05: trialBlockReason: được phép -> null; đã học thử -> nói rõ, kể cả khi đã kết nối")
    void utcid05_blockReasonForButton() {
        // trialBlockReason theo email trả đúng lý do như lúc tạo; được phép thì null
        {
            asLearner();
            assertNull(service.trialBlockReason(LEARNER_EMAIL, tutor.getTutorId()));
            when(bookings.existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusIn(learner.getLearnerId(), tutor.getTutorId(),
                    List.of(TrialBookingStatus.COMPLETED))).thenReturn(true);
            assertTrue(service.trialBlockReason(LEARNER_EMAIL, tutor.getTutorId()).startsWith("Bạn đã học thử với gia sư này rồi"));
        }
        // Đã học thử và đã kết nối -> nói rõ là đã học thử (không phải "đã kết nối")
        {
            asLearner();
            when(bookings.existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusIn(learner.getLearnerId(), tutor.getTutorId(),
                    List.of(TrialBookingStatus.COMPLETED))).thenReturn(true);
            when(connections.existsByLearnerLearnerIdAndTutorTutorIdAndStatus(learner.getLearnerId(), tutor.getTutorId(),
                    ConnectionRequestStatus.ACCEPTED)).thenReturn(true);
            assertTrue(service.trialBlockReason(LEARNER_EMAIL, tutor.getTutorId()).startsWith("Bạn đã học thử với gia sư này rồi"));
        }
    }

    @Test @DisplayName("UTCID06: Giờ trùng lịch bận của gia sư hoặc của học viên với gia sư khác -> 409")
    void utcid06_slotBusy() {
        // Lịch học viên - Test 3: ca đã được gia sư khác đồng ý (chưa mở lớp) cùng giờ -> chặn học thử 409
        {
            ready();
            var vn = START.atZoneSameInstant(VN);
            int dow = com.kizuna.features.booking.service.ConnectionSchedulePlanner.dayOfWeekOf(vn.toLocalDate());
            when(busyLoader.load(any(), any(), any(), any(), any())).thenReturn(new BusyIndex(
                    List.of(new WeeklyBusy(dow, java.time.LocalTime.MIN, java.time.LocalTime.MAX, BusyKind.LEARNER_COURSE)), List.of()));
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().contains("bạn đã có buổi học với gia sư khác"));
            assertNothingSaved();
        }
        // Lịch học viên - Test 4: học thử ĐANG CHỜ DUYỆT với gia sư khác đè giờ -> chặn học thử 409
        {
            ready();
            var vn = START.atZoneSameInstant(VN);
            when(busyLoader.load(any(), any(), any(), any(), any())).thenReturn(new BusyIndex(List.of(), List.of(
                    new DatedBusy(vn.toLocalDate(), vn.toLocalTime().plusMinutes(15), vn.toLocalTime().plusMinutes(45),
                            BusyKind.LEARNER_PENDING_TRIAL))));
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().contains("bạn đang có yêu cầu học thử với gia sư khác"));
            assertNothingSaved();
        }
        // Gia sư đã bận giờ đó -> 409 'Giờ này đã kín: ...'
        {
            ready();
            busyAt(START, BusyKind.TRIAL);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertEquals("Giờ này đã kín: gia sư đã có lịch học thử. Vui lòng chọn giờ khác.", ex.getMessage());
            assertNothingSaved();
        }
        // Học viên đã có buổi đã xác nhận với gia sư khác giờ đó -> 409
        {
            ready();
            busyAt(START, BusyKind.LEARNER_TRIAL);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().contains("bạn đã có buổi học thử với gia sư khác vào giờ này"));
        }
    }

    @Test @DisplayName("UTCID07: Lịch học viên - Test 5: học thử khác kết thúc đúng lúc buổi mới bắt đầu (nối tiếp) -> cho đặt")
    void utcid07_backToBackTrialAllowed() {
        ready();
        var vn = START.atZoneSameInstant(VN);
        when(busyLoader.load(any(), any(), any(), any(), any())).thenReturn(new BusyIndex(List.of(), List.of(
                new DatedBusy(vn.toLocalDate(), vn.toLocalTime().minusMinutes(30), vn.toLocalTime(), BusyKind.LEARNER_PENDING_TRIAL))));
        assertDoesNotThrow(() -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
        verify(bookings).save(any(TrialBooking.class));
    }

    @Test @DisplayName("UTCID08: Tối đa 3 buổi học thử đang mở: đang có 2 -> tạo được; đang có 3 -> 409")
    void utcid08_activeTrialLimit() {
        // Đang có 2 buổi học thử đang mở -> buổi thứ 3 vẫn được tạo
        {
            ready();
            when(bookings.countByLearnerLearnerIdAndBookingStatusIn(learner.getLearnerId(), BookingLimits.OPEN_TRIAL_STATUSES)).thenReturn(2L);
            service.createTrialBooking(LEARNER_EMAIL, request(START));
            verify(bookings).save(any(TrialBooking.class));
        }
        clearInvocations(bookings, connections);
        // Đang có 3 buổi học thử đang mở (biên trên) -> buổi thứ 4 bị chặn 409
        {
            ready();
            when(bookings.countByLearnerLearnerIdAndBookingStatusIn(learner.getLearnerId(), BookingLimits.OPEN_TRIAL_STATUSES)).thenReturn(3L);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Bạn đang có 3 buổi học thử chưa diễn ra"));
            assertNothingSaved();
        }
    }

    @Test @DisplayName("UTCID09: Mốc chờ sau khi bị từ chối là 24 giờ; vừa bị từ chối -> 409")
    void utcid09_declineCooldown() {
        // Mốc kiểm tra từ chối là 24 giờ trước -> lần từ chối cũ hơn không chặn
        {
            ready();
            service.createTrialBooking(LEARNER_EMAIL, request(START));

            ArgumentCaptor<OffsetDateTime> since = ArgumentCaptor.forClass(OffsetDateTime.class);
            verify(bookings).existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusAndUpdatedAtAfter(
                    eq(learner.getLearnerId()), eq(tutor.getTutorId()), eq(TrialBookingStatus.DECLINED), since.capture());
            long hours = Duration.between(since.getValue(), OffsetDateTime.now()).toMinutes();
            assertTrue(Math.abs(hours - 24 * 60) <= 1, "mốc phải là 24 giờ trước, thực tế " + hours + " phút");
            verify(bookings).save(any(TrialBooking.class));
        }
        // Gia sư vừa từ chối trong 24 giờ -> 409 chờ 24 giờ
        {
            ready();
            when(bookings.existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusAndUpdatedAtAfter(
                    eq(learner.getLearnerId()), eq(tutor.getTutorId()), eq(TrialBookingStatus.DECLINED), any())).thenReturn(true);
            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Gia sư vừa từ chối yêu cầu học thử của bạn. Bạn có thể gửi lại sau 24 giờ"));
        }
    }

    @Test @DisplayName("UTCID10: Ngoài lịch rảnh mà không đề xuất -> 400; giờ đề xuất trùng lịch bận -> 409")
    void utcid10_offScheduleRejected() {
        // Giờ ngoài lịch rảnh và không chọn 'Đề xuất giờ khác' -> 400
        {
            ready();
            when(bookings.isWithinAvailability(any(), anyInt(), any(), any())).thenReturn(false);
            var ex = assertThrows(BadRequestException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Giờ bạn chọn nằm ngoài lịch rảnh của gia sư."));
            assertNothingSaved();
        }
        // Giờ đề xuất trùng lịch bận của gia sư -> 409
        {
            ready();
            when(bookings.isWithinAvailability(any(), anyInt(), any(), any())).thenReturn(false);
            busyAt(START, BusyKind.TUTOR_CLASS);
            CreateTrialBookingRequestDTO req = request(START);
            req.setOffSchedule(true);

            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, req));
            assertTrue(ex.getMessage().startsWith("Giờ này đã kín"));
            verify(connections, never()).save(any(ConnectionRequest.class));
        }
    }

    @Test @DisplayName("UTCID11: Tài khoản gia sư đặt -> 403; gia sư chưa duyệt / hết gói hội viên -> 400")
    void utcid11_notEligible() {
        // Tài khoản gia sư đặt học thử -> 403
        {
            asTutor();
            var ex = assertThrows(AccessDeniedException.class, () -> service.createTrialBooking(TUTOR_EMAIL, request(START)));
            assertEquals("Chỉ tài khoản học viên mới có thể đặt lịch học thử", ex.getMessage());
        }
        // Gia sư chưa được duyệt -> 400 chưa sẵn sàng nhận học viên
        {
            ready();
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            var ex = assertThrows(BadRequestException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertTrue(ex.getMessage().startsWith("Gia sư hiện chưa sẵn sàng nhận học viên mới."));
            assertNothingSaved();
        }
        tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
        // Gia sư hết gói hội viên -> 400 'Gia sư hiện chưa sẵn sàng nhận học viên mới. Vui lòng chọn gia sư khác.'
        {
            ready();
            when(membership.hasActiveMembership(eq(tutor.getTutorId()), any())).thenReturn(false);
            var ex = assertThrows(BadRequestException.class, () -> service.createTrialBooking(LEARNER_EMAIL, request(START)));
            assertEquals("Gia sư hiện chưa sẵn sàng nhận học viên mới. Vui lòng chọn gia sư khác.", ex.getMessage());
        }
    }

    @Test @DisplayName("UTCID12: Yêu cầu chờ quá hạn của chính học viên được chuyển Hết hạn trước khi kiểm tra giới hạn")
    void utcid12_expiresOwnStaleRequests() {
        ready();
        TrialBooking stale = booking(TrialBookingStatus.PENDING, 1);
        when(bookings.findStalePendingOfLearnerLocked(eq(learner.getLearnerId()), eq(TrialBookingStatus.PENDING), any(), any()))
                .thenReturn(List.of(stale));

        service.createTrialBooking(LEARNER_EMAIL, request(START));

        assertEquals(TrialBookingStatus.EXPIRED, stale.getBookingStatus());
        assertEquals(ConnectionRequestStatus.EXPIRED, stale.getConnectionRequest().getStatus());
    }

    // ---- UC-07.02 Đề xuất giờ ngoài lịch rảnh ----

    @Test @DisplayName("UTCID13: Đề xuất giờ ngoài lịch rảnh -> lưu Pending, đánh dấu ngoài lịch rảnh")
    void utcid13_proposeOffSchedule() {
        ready();
        when(bookings.isWithinAvailability(any(), anyInt(), any(), any())).thenReturn(false);
        CreateTrialBookingRequestDTO req = request(START);
        req.setOffSchedule(true);

        service.createTrialBooking(LEARNER_EMAIL, req);

        verify(bookings).save(argThat((TrialBooking b) -> b.getOffSchedule() && b.getBookingStatus() == TrialBookingStatus.PENDING));
    }

    @Test @DisplayName("UTCID14: Đề xuất ngoài lịch rảnh tối đa 2 lần / 7 ngày: lần 2 được, lần 3 -> 409")
    void utcid14_proposalLimit() {
        // Đã đề xuất 1 lần -> lần thứ 2 vẫn được
        {
            ready();
            when(bookings.isWithinAvailability(any(), anyInt(), any(), any())).thenReturn(false);
            when(bookings.countOffScheduleSince(eq(learner.getLearnerId()), eq(tutor.getTutorId()), any())).thenReturn(1L);
            CreateTrialBookingRequestDTO req = request(START);
            req.setOffSchedule(true);

            service.createTrialBooking(LEARNER_EMAIL, req);
            verify(bookings).save(any(TrialBooking.class));
        }
        clearInvocations(bookings, connections);
        // Đã đề xuất 2 lần trong 7 ngày với gia sư này -> lần thứ 3 bị chặn 409
        {
            ready();
            when(bookings.isWithinAvailability(any(), anyInt(), any(), any())).thenReturn(false);
            when(bookings.countOffScheduleSince(eq(learner.getLearnerId()), eq(tutor.getTutorId()), any())).thenReturn(2L);
            CreateTrialBookingRequestDTO req = request(START);
            req.setOffSchedule(true);

            var ex = assertThrows(ConflictException.class, () -> service.createTrialBooking(LEARNER_EMAIL, req));
            assertTrue(ex.getMessage().startsWith("Bạn chỉ có thể đề xuất giờ ngoài lịch rảnh tối đa 2 lần mỗi tuần"));
            assertNothingSaved();
        }
    }
}
