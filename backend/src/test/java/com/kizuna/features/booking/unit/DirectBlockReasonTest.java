package com.kizuna.features.booking.unit;

import com.kizuna.features.booking.entity.ConnectionRequestStatus;
import com.kizuna.features.booking.entity.ConnectionRequestType;
import com.kizuna.features.booking.service.BookingLimits;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-08 - ConnectionRequestServiceImpl.directBlockReason(email, tutorId): lý do học viên chưa gửi được yêu cầu kết nối.
 */
class DirectBlockReasonTest extends ConnectionUnitTestBase {

    private final UUID learnerId = learner.getLearnerId();
    private final UUID tutorId = tutor.getTutorId();

    private void declinedRecently() {
        when(requests.existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatusAndRespondedAtAfter(
                eq(learnerId), eq(tutorId), eq(ConnectionRequestType.DIRECT), eq(ConnectionRequestStatus.DECLINED), any()))
                .thenReturn(true);
    }

    @Test @DisplayName("UTCID01: Học viên chưa có quan hệ nào với gia sư -> null (gửi được)")
    void utcid01_free() {
        asLearner();
        assertNull(service.directBlockReason(LEARNER_EMAIL, tutorId));
    }

    @Test @DisplayName("UTCID02: Gia sư vừa từ chối trong 24 giờ -> báo chờ 24 giờ, mốc tính đúng 24 giờ trước")
    void utcid02_declineCooldown() {
        asLearner();
        declinedRecently();
        OffsetDateTime before = OffsetDateTime.now();

        assertEquals("Gia sư vừa từ chối yêu cầu kết nối của bạn. Bạn có thể gửi lại sau 24 giờ, hoặc chọn gia sư khác.",
                service.directBlockReason(LEARNER_EMAIL, tutorId));

        ArgumentCaptor<OffsetDateTime> since = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(requests).existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatusAndRespondedAtAfter(
                any(), any(), any(), any(), since.capture());
        assertFalse(since.getValue().isBefore(before.minusHours(24)));
        assertFalse(since.getValue().isAfter(OffsetDateTime.now().minusHours(24)));
    }

    @Test @DisplayName("UTCID03: Đang học thử / đang chờ phản hồi / đang có khóa học -> đúng lý do chặn")
    void utcid03_existingRelation() {
        // Còn buổi học thử chưa kết thúc với gia sư -> báo học thử xong hoặc hủy trước
        {
            asLearner();
            when(trials.existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusInAndScheduledEndTimeAfter(
                    eq(learnerId), eq(tutorId), eq(BookingLimits.OPEN_TRIAL_STATUSES), any())).thenReturn(true);
            assertEquals("Bạn đang có buổi học thử với gia sư này. Hãy học thử xong hoặc hủy buổi học thử rồi gửi yêu cầu kết nối.",
                    service.directBlockReason(LEARNER_EMAIL, tutorId));
        }
        // Đã gửi yêu cầu, gia sư chưa phản hồi -> báo đang chờ
        {
            asLearner();
            when(requests.existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(
                    learnerId, tutorId, ConnectionRequestType.DIRECT, ConnectionRequestStatus.PENDING)).thenReturn(true);
            assertEquals("Bạn đã gửi yêu cầu kết nối tới gia sư này và đang chờ gia sư phản hồi.",
                    service.directBlockReason(LEARNER_EMAIL, tutorId));
        }
        // Đang có khóa học kết nối với gia sư -> báo vào lớp học để trao đổi
        {
            asLearner();
            when(requests.existsActiveDirectConnection(learnerId, tutorId)).thenReturn(true);
            assertEquals("Bạn đang có khóa học kết nối với gia sư này. Hãy vào lớp học để trao đổi lịch học.",
                    service.directBlockReason(LEARNER_EMAIL, tutorId));
        }
    }

    @Test @DisplayName("UTCID04: Email không tồn tại hoặc tài khoản không có hồ sơ học viên -> null, không truy vấn yêu cầu")
    void utcid04_notLearner() {
        // Email không tồn tại -> null, không truy vấn yêu cầu kết nối
        {
            when(users.findByEmail("none@test.com")).thenReturn(Optional.empty());
            assertNull(service.directBlockReason("none@test.com", tutorId));
            verifyNoInteractions(requests, trials);
        }
        // Tài khoản chưa có hồ sơ học viên (gia sư) -> null, không truy vấn yêu cầu kết nối
        {
            when(users.findByEmail(TUTOR_EMAIL)).thenReturn(Optional.of(tutorUser));
            when(learners.findByUser(tutorUser)).thenReturn(Optional.empty());
            assertNull(service.directBlockReason(TUTOR_EMAIL, tutorId));
            verifyNoInteractions(requests, trials);
        }
    }
}
