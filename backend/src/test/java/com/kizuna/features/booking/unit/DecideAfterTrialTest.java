package com.kizuna.features.booking.unit;

import com.kizuna.core.exception.BadRequestException;
import com.kizuna.features.booking.entity.ConnectionRequestStatus;
import com.kizuna.features.booking.entity.TrialBooking;
import com.kizuna.features.booking.entity.TrialBookingStatus;
import com.kizuna.features.booking.service.BookingLimits;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-08 / UC-08.01 Quyết định sau buổi học thử (thay cho "gia sư đồng ý kết nối"):
 * học viên không học tiếp (declineContinueAfterTrial) và tự đóng khi quá hạn quyết định (expireUndecidedTrials).
 * Học tiếp = học viên gửi yêu cầu kết nối, gia sư chấp nhận (ConnectionRespondTest).
 */
class DecideAfterTrialTest extends TrialUnitTestBase {

    @Test @DisplayName("UTCID01: Học viên không học tiếp sau buổi học thử đã hoàn thành -> yêu cầu Cancelled, báo gia sư")
    void utcid01_declineContinue() {
        asLearner();
        TrialBooking b = booking(TrialBookingStatus.COMPLETED, -2);

        service.declineContinueAfterTrial(LEARNER_EMAIL, BOOKING_ID);

        assertEquals(ConnectionRequestStatus.CANCELLED, b.getConnectionRequest().getStatus());
        assertEquals(TrialBookingStatus.COMPLETED, b.getBookingStatus());
        verify(events).publish(contains(":not-continue"), eq("TRIAL"), any(), any(), eq("/tutor/connections"),
                eq(List.of(tutorUser.getUserId())));
    }

    @Test @DisplayName("UTCID02: Buổi chưa hoàn thành -> 400; không phải học viên của buổi -> 403")
    void utcid02_cannotDecide() {
        // Buổi học thử chưa hoàn thành -> 400
        {
            asLearner();
            TrialBooking b = booking(TrialBookingStatus.CONFIRMED, 5);
            var ex = assertThrows(BadRequestException.class, () -> service.declineContinueAfterTrial(LEARNER_EMAIL, BOOKING_ID));
            assertEquals("Chỉ có thể quyết định sau khi buổi học thử đã hoàn thành", ex.getMessage());
            assertEquals(ConnectionRequestStatus.PENDING, b.getConnectionRequest().getStatus());
        }
        // Người khác (không phải học viên của buổi) -> 403
        {
            asStranger("khac@test.com");
            booking(TrialBookingStatus.COMPLETED, -2);
            assertThrows(AccessDeniedException.class, () -> service.declineContinueAfterTrial("khac@test.com", BOOKING_ID));
        }
    }

    @Test @DisplayName("UTCID03: Quá " + BookingLimits.TRIAL_DECISION_DEADLINE_DAYS + " ngày chưa quyết định -> yêu cầu Expired")
    void utcid03_expireUndecided() {
        TrialBooking b = booking(TrialBookingStatus.COMPLETED, -24 * 8);
        when(bookings.findUndecidedAfterTrial(eq(TrialBookingStatus.COMPLETED), eq(ConnectionRequestStatus.PENDING), any(OffsetDateTime.class)))
                .thenReturn(List.of(b));

        assertEquals(1, service.expireUndecidedTrials());
        assertEquals(ConnectionRequestStatus.EXPIRED, b.getConnectionRequest().getStatus());
        assertNotNull(b.getConnectionRequest().getRespondedAt());
    }
}
