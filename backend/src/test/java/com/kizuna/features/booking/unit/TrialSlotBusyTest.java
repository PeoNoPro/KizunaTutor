package com.kizuna.features.booking.unit;

import com.kizuna.features.booking.entity.TrialBooking;
import com.kizuna.features.booking.entity.TrialBookingStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-06 / UC-06.03, UC-06.05 - TrialBookingServiceImpl.hasActiveBookingsInSlot(tutorId, dayOfWeek, start, end):
 * ca rảnh có buổi học thử đang chờ / đã xác nhận hay không. Thứ: 1 = Chủ nhật, 2 = Thứ Hai ... 7 = Thứ Bảy.
 */
class TrialSlotBusyTest extends TrialUnitTestBase {

    /** Gia sư có một buổi học thử; 2026-12-21 là Thứ Hai. */
    private void trial(String start, String end) {
        TrialBooking b = TrialBooking.builder().bookingId(BOOKING_ID).tutor(tutor).learner(learner)
                .scheduledStartTime(start == null ? null : OffsetDateTime.parse(start))
                .scheduledEndTime(end == null ? null : OffsetDateTime.parse(end))
                .bookingStatus(TrialBookingStatus.CONFIRMED).build();
        when(bookings.findByTutorTutorIdAndBookingStatusIn(eq(tutor.getTutorId()), argThat(s ->
                s != null && s.containsAll(List.of(TrialBookingStatus.PENDING, TrialBookingStatus.CONFIRMED)))))
                .thenReturn(List.of(b));
    }

    private boolean busy(Integer day, String start, String end) {
        return service.hasActiveBookingsInSlot(tutor.getTutorId(), day, LocalTime.parse(start), LocalTime.parse(end));
    }

    @Test @DisplayName("UTCID01: Buổi học thử nằm trong ca hoặc chồng một phần -> true")
    void utcid01_overlap() {
        // Buổi học thử nằm trong ca, đúng thứ -> true
        {
            trial("2026-12-21T18:30:00+07:00", "2026-12-21T19:00:00+07:00");
            assertTrue(busy(2, "18:00", "20:00"));
        }
        // Buổi học thử chỉ chồng một phần ca -> true
        {
            trial("2026-12-21T17:45:00+07:00", "2026-12-21T18:15:00+07:00");
            assertTrue(busy(2, "18:00", "20:00"));
        }
    }

    @Test @DisplayName("UTCID02: Không có buổi / buổi sát ca / khác thứ -> false")
    void utcid02_noOverlap() {
        // Gia sư không có buổi học thử đang mở -> false
        {
            assertFalse(busy(2, "18:00", "20:00"));
        }
        // Buổi học thử sát ca (kết thúc đúng lúc ca bắt đầu / bắt đầu đúng lúc ca kết thúc) -> false
        {
            trial("2026-12-21T18:00:00+07:00", "2026-12-21T18:30:00+07:00");
            assertFalse(busy(2, "18:30", "20:00"));
            assertFalse(busy(2, "16:00", "18:00"));
        }
        // Cùng giờ nhưng khác thứ -> false
        {
            trial("2026-12-21T18:30:00+07:00", "2026-12-21T19:00:00+07:00");
            assertFalse(busy(3, "18:00", "20:00"));
        }
    }

    @Test @DisplayName("UTCID03: Giờ lưu theo UTC -> quy đổi sang giờ Việt Nam (Chủ nhật 23:30 UTC = Thứ Hai 06:30)")
    void utcid03_convertsToVietnamTime() {
        trial("2026-12-20T23:30:00Z", "2026-12-21T00:00:00Z");
        assertTrue(busy(2, "06:00", "08:00"));
        assertFalse(busy(1, "06:00", "08:00"));
    }

    @Test @DisplayName("UTCID04: Buổi chưa có giờ hoặc không truyền thứ -> false, không lỗi")
    void utcid04_missingData() {
        // Buổi học thử chưa có giờ -> bỏ qua, false
        {
            trial(null, null);
            assertFalse(busy(2, "18:00", "20:00"));
        }
        // Không truyền thứ (null) -> false, không lỗi
        {
            trial("2026-12-21T18:30:00+07:00", "2026-12-21T19:00:00+07:00");
            assertFalse(busy(null, "18:00", "20:00"));
        }
    }

    @Test @DisplayName("UTCID05: Buổi gia sư đã dời lịch (Rescheduled = đã chốt) trong ca -> true")
    void utcid05_rescheduled() {
        TrialBooking b = TrialBooking.builder().bookingStatus(TrialBookingStatus.RESCHEDULED)
                .scheduledStartTime(OffsetDateTime.parse("2026-12-21T18:30:00+07:00"))
                .scheduledEndTime(OffsetDateTime.parse("2026-12-21T19:00:00+07:00")).build();
        when(bookings.findByTutorTutorIdAndBookingStatusIn(eq(tutor.getTutorId()),
                argThat(s -> s != null && s.contains(TrialBookingStatus.RESCHEDULED)))).thenReturn(List.of(b));
        assertTrue(busy(2, "18:00", "20:00"));
    }

    @Test @DisplayName("UTCID06: Buổi kết thúc đúng nửa đêm hoặc qua ngày sau -> vẫn tính là bận trong ngày bắt đầu")
    void utcid06_endsAtMidnight() {
        trial("2026-12-21T23:30:00+07:00", "2026-12-22T00:00:00+07:00");
        assertTrue(busy(2, "22:00", "23:59"));
        trial("2026-12-21T23:45:00+07:00", "2026-12-22T00:15:00+07:00");
        assertTrue(busy(2, "22:00", "23:59"));
        assertFalse(busy(2, "20:00", "22:00"));
    }
}
