package com.kizuna.features.booking.unit;

import com.kizuna.core.exception.BadRequestException;
import com.kizuna.features.admin.service.BookingPolicySnapshotProvider;
import com.kizuna.features.booking.dto.request.CreateTrialBookingRequestDTO;
import com.kizuna.features.booking.entity.TrialBooking;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Đặt học thử theo cấu hình "Đặt học thử" của Admin (FE-11): thời lượng, thời gian tối thiểu đặt trước,
 * chốt cấu hình vào lượt đặt; cấu hình thiếu/lệch thì dùng mặc định 30 phút.
 */
class TrialBookPolicyTest extends TrialUnitTestBase {
    private static final OffsetDateTime START = OffsetDateTime.now().plusDays(2).withNano(0);
    private final BookingPolicySnapshotProvider policies = mock(BookingPolicySnapshotProvider.class);

    private CreateTrialBookingRequestDTO request(OffsetDateTime start) {
        return CreateTrialBookingRequestDTO.builder().tutorId(tutor.getTutorId()).scheduledStartTime(start)
                .contactEmail(LEARNER_EMAIL).contactPhone("0912345678").shareContact(true).build();
    }

    private void ready(BookingPolicySnapshotProvider.Snapshot policy) {
        asLearner();
        when(tutors.findById(tutor.getTutorId())).thenReturn(Optional.of(tutor));
        when(policies.tryLockCurrent()).thenReturn(Optional.ofNullable(policy));
        ReflectionTestUtils.setField(service, "bookingPolicies", policies);
    }

    private TrialBooking savedBooking() {
        ArgumentCaptor<TrialBooking> saved = ArgumentCaptor.forClass(TrialBooking.class);
        verify(bookings).save(saved.capture());
        return saved.getValue();
    }

    @Test @DisplayName("Cấu hình 45 phút -> buổi học thử dài 45 phút, chốt phiên bản cấu hình vào lượt đặt")
    void usesConfiguredDurationAndSnapshots() {
        UUID revision = UUID.randomUUID();
        ready(new BookingPolicySnapshotProvider.Snapshot(revision, 45, 2));
        service.createTrialBooking(LEARNER_EMAIL, request(START));
        TrialBooking b = savedBooking();
        assertEquals(45, Duration.between(b.getScheduledStartTime(), b.getScheduledEndTime()).toMinutes());
        assertEquals(revision, b.getPolicyRevisionId());
        assertEquals(45, b.getPolicyDurationMinutes());
        assertEquals(2, b.getPolicyMinAdvanceHours());
    }

    @Test @DisplayName("Gửi thời lượng khác cấu hình -> 400 báo đúng số phút của cấu hình")
    void rejectsDurationDifferentFromConfig() {
        ready(new BookingPolicySnapshotProvider.Snapshot(UUID.randomUUID(), 45, 0));
        CreateTrialBookingRequestDTO req = request(START);
        req.setDurationMinutes(30);
        var ex = assertThrows(BadRequestException.class, () -> service.createTrialBooking(LEARNER_EMAIL, req));
        assertEquals("Thời lượng buổi học thử là 45 phút", ex.getMessage());
        verify(bookings, never()).save(any());
    }

    @Test @DisplayName("Đặt sớm hơn số giờ đặt trước tối thiểu -> 400")
    void rejectsTooLateBooking() {
        ready(new BookingPolicySnapshotProvider.Snapshot(UUID.randomUUID(), 30, 12));
        var ex = assertThrows(BadRequestException.class,
                () -> service.createTrialBooking(LEARNER_EMAIL, request(OffsetDateTime.now().plusHours(3))));
        assertEquals("Buổi học thử phải được đặt trước giờ học ít nhất 12 giờ.", ex.getMessage());
        verify(bookings, never()).save(any());
    }

    @Test @DisplayName("Cấu hình thiếu hoặc lệch -> vẫn đặt được, mặc định 30 phút, không chốt cấu hình")
    void fallsBackWhenConfigMissing() {
        ready(null);
        service.createTrialBooking(LEARNER_EMAIL, request(START));
        TrialBooking b = savedBooking();
        assertEquals(30, Duration.between(b.getScheduledStartTime(), b.getScheduledEndTime()).toMinutes());
        assertNull(b.getPolicyRevisionId());
    }

    @Test @DisplayName("API công khai trả thời lượng và số giờ đặt trước hiện hành")
    void currentPolicyForPublicPages() {
        when(policies.current()).thenReturn(Optional.of(new BookingPolicySnapshotProvider.Snapshot(UUID.randomUUID(), 30, 0)));
        ReflectionTestUtils.setField(service, "bookingPolicies", policies);
        assertEquals(Map.of("durationMinutes", 30, "minAdvanceHours", 0), service.currentTrialPolicy());
    }
}
