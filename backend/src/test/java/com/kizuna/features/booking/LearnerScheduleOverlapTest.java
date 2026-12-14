package com.kizuna.features.booking;

import com.kizuna.features.booking.repository.ConnectionRequestSlotRepository;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.BusyIndex;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.BusyKind;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.DatedBusy;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.PlannedSession;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.WeeklyBusy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Luật trùng giờ dùng chung cho lịch học viên và lịch gia sư: so CẢ khoảng thời gian,
 * trùng khi bắt_đầu_mới < kết_thúc_cũ VÀ kết_thúc_mới > bắt_đầu_cũ; nối tiếp nhau không tính là trùng.
 */
class LearnerScheduleOverlapTest {
    /** Thứ ba 08/12/2026 (quy ước 1 = Chủ nhật → Thứ ba = 3). */
    private static final LocalDate TUE = LocalDate.of(2026, 12, 8);

    private static boolean clashes(BusyIndex busy, String start, String end) {
        return busy.conflictOf(new PlannedSession(TUE, ConnectionSchedulePlanner.dayOfWeekOf(TUE),
                LocalTime.parse(start), LocalTime.parse(end))).isPresent();
    }

    @Test
    @DisplayName("Test 1-2: lớp cố định Thứ ba 10:00–13:00 → 9:00–10:30, 12:30–14:00, 11:00–11:30 trùng; 8:30–10:00, 13:00–14:00 không")
    void classTuesday10to13() {
        assertEquals(3, ConnectionSchedulePlanner.dayOfWeekOf(TUE));
        BusyIndex busy = new BusyIndex(List.of(new WeeklyBusy(3, LocalTime.of(10, 0), LocalTime.of(13, 0), BusyKind.LEARNER_CLASS)), List.of());

        assertTrue(clashes(busy, "09:00", "10:30"));
        assertTrue(clashes(busy, "12:30", "14:00"));
        assertTrue(clashes(busy, "11:00", "11:30"));
        assertFalse(clashes(busy, "08:30", "10:00"));
        assertFalse(clashes(busy, "13:00", "14:00"));
    }

    @Test
    @DisplayName("Test 4-5: học thử đang chờ 10:00–10:30 → 10:15–10:45 trùng; 10:30–11:00 nối tiếp, không trùng")
    void pendingTrial10to1030() {
        BusyIndex busy = new BusyIndex(List.of(),
                List.of(new DatedBusy(TUE, LocalTime.of(10, 0), LocalTime.of(10, 30), BusyKind.LEARNER_PENDING_TRIAL)));

        assertTrue(clashes(busy, "10:15", "10:45"));
        assertFalse(clashes(busy, "10:30", "11:00"));
        assertFalse(clashes(busy, "09:30", "10:00"));
    }

    @Test
    @DisplayName("Test 6: ca giữ chỗ của học viên chỉ tính kết nối ĐÃ ĐỒNG Ý (từ chối / hủy / hết hạn không chặn)")
    void heldSlotOnlyCountsAccepted() throws Exception {
        String sql = ConnectionRequestSlotRepository.class.getMethod("existsLearnerHeldSlotOverlap",
                java.util.UUID.class, java.util.UUID.class, java.util.UUID.class, int.class, LocalTime.class, LocalTime.class)
                .getAnnotation(Query.class).value();
        assertTrue(sql.contains("cr.status = 'ACCEPTED'"));
        assertTrue(sql.contains("cr.tutor_id <> :excludeTutorId"));
        // So cả ca: bắt đầu < kết thúc ca kia VÀ kết thúc > bắt đầu ca kia
        assertTrue(sql.contains("s.start_time < :endTime"));
        assertTrue(sql.contains("> :startTime"));
    }
}
