package com.kizuna.features.booking.unit;

import com.kizuna.features.booking.entity.ConnectionRequestStatus;
import com.kizuna.features.booking.entity.ConnectionRequestType;
import com.kizuna.features.booking.service.BookingLimits;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/** Trạng thái quan hệ học viên - gia sư cho trang hồ sơ gia sư (ConnectionRequestServiceImpl.relationStatus). */
class ConnectionRelationStatusTest extends ConnectionUnitTestBase {

    @Test @DisplayName("UTCID01: Quan hệ với một gia sư: NONE / TRIAL_OPEN / PENDING_DIRECT / STUDYING, mức cao được ưu tiên")
    void utcid01_relationStatus() {
        // Chưa có gì với gia sư -> NONE
        {
            asLearner();
            assertEquals("NONE", service.relationStatus(LEARNER_EMAIL, tutor.getTutorId()));
        }
        // Buổi học thử đang mở -> TRIAL_OPEN
        {
            asLearner();
            when(trials.existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusIn(learner.getLearnerId(), tutor.getTutorId(),
                    BookingLimits.OPEN_TRIAL_STATUSES)).thenReturn(true);
            assertEquals("TRIAL_OPEN", service.relationStatus(LEARNER_EMAIL, tutor.getTutorId()));
        }
        // Yêu cầu kết nối đang chờ -> PENDING_DIRECT
        {
            asLearner();
            when(requests.existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(learner.getLearnerId(), tutor.getTutorId(),
                    ConnectionRequestType.DIRECT, ConnectionRequestStatus.PENDING)).thenReturn(true);
            assertEquals("PENDING_DIRECT", service.relationStatus(LEARNER_EMAIL, tutor.getTutorId()));
        }
        // Đang học (lớp mở / đã kết nối) -> STUDYING, ưu tiên hơn yêu cầu đang chờ
        {
            asLearner();
            when(requests.existsActiveDirectConnection(learner.getLearnerId(), tutor.getTutorId())).thenReturn(true);
            when(requests.existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(learner.getLearnerId(), tutor.getTutorId(),
                    ConnectionRequestType.DIRECT, ConnectionRequestStatus.PENDING)).thenReturn(true);
            assertEquals("STUDYING", service.relationStatus(LEARNER_EMAIL, tutor.getTutorId()));
        }
    }

    @Test @DisplayName("UTCID02: Danh sách gia sư: mức 1/2/3/4 từ query -> STUDYING / PENDING_DIRECT / TRIAL_OPEN / TRIAL_DONE theo từng gia sư")
    void utcid02_relationsOfLearner() {
        asLearner();
        java.util.UUID a = java.util.UUID.randomUUID(), b = java.util.UUID.randomUUID(), c = java.util.UUID.randomUUID(), d = java.util.UUID.randomUUID();
        when(requests.findRelationsOfLearner(learner.getLearnerId())).thenReturn(java.util.List.of(
                new Object[]{a, 1}, new Object[]{b, 2}, new Object[]{c, 3}, new Object[]{d, 4}));
        assertEquals(java.util.Map.of(a.toString(), "STUDYING", b.toString(), "PENDING_DIRECT", c.toString(), "TRIAL_OPEN",
                        d.toString(), "TRIAL_DONE"),
                service.relationsOfLearner(LEARNER_EMAIL));
    }
}
