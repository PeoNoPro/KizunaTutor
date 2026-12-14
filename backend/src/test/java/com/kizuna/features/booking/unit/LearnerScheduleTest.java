package com.kizuna.features.booking.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowCallbackHandler;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-08 - ConnectionRequestServiceImpl.learnerSchedule(email): lịch bận của học viên (lớp, ca đã kết nối, học thử).
 * JdbcTemplate là mock nên chỉ kiểm tra cách chuyển dòng kết quả, không kiểm tra điều kiện WHERE của SQL.
 */
class LearnerScheduleTest extends ConnectionUnitTestBase {

    private static final String CLASS_SQL = "FROM class_schedules";
    private static final String CONNECTION_SQL = "FROM connection_request_slots";
    private static final String TRIAL_SQL = "FROM trial_bookings";

    /** Truy vấn có chứa `sqlPart` của đúng học viên này trả một dòng với các cột (tên, giá trị). */
    private void row(String sqlPart, Integer dow, String... columns) throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        if (dow != null) when(rs.getInt("dow")).thenReturn(dow);
        for (int i = 0; i < columns.length; i += 2) when(rs.getString(columns[i])).thenReturn(columns[i + 1]);
        doAnswer(inv -> {
            inv.<RowCallbackHandler>getArgument(1).processRow(rs);
            return null;
        }).when(jdbc).query(contains(sqlPart), any(RowCallbackHandler.class), eq(learner.getLearnerId()));
    }

    @Test @DisplayName("UTCID01: Có lớp chính thức -> weekly có mục CLASS kèm tên lớp và tên gia sư")
    void utcid01_class() throws SQLException {
        asLearner();
        row(CLASS_SQL, 2, "s", "18:00", "e", "19:30", "title", "Lớp N3", "tutor_name", "Gia Su A");

        Map<String, Object> data = service.learnerSchedule(LEARNER_EMAIL);

        assertEquals(List.of(Map.of("dayOfWeek", 2, "startTime", "18:00", "endTime", "19:30",
                "kind", "CLASS", "label", "lớp Lớp N3 với Gia Su A")), data.get("weekly"));
        assertEquals(List.of(), data.get("trials"));
    }

    @Test @DisplayName("UTCID02: Có ca đã được gia sư đồng ý, chưa tạo lớp -> weekly có mục CONNECTION")
    void utcid02_connection() throws SQLException {
        asLearner();
        row(CONNECTION_SQL, 7, "s", "08:00", "e", "09:30", "tutor_name", "Gia Su B");

        assertEquals(List.of(Map.of("dayOfWeek", 7, "startTime", "08:00", "endTime", "09:30",
                "kind", "CONNECTION", "label", "ca đã kết nối với Gia Su B")), service.learnerSchedule(LEARNER_EMAIL).get("weekly"));
    }

    @Test @DisplayName("UTCID03: Có buổi học thử sắp tới -> trials có ngày, giờ, trạng thái, gia sư; weekly rỗng")
    void utcid03_trial() throws SQLException {
        asLearner();
        String tutorId = tutor.getTutorId().toString();
        row(TRIAL_SQL, null, "d", "2026-12-20", "s", "20:00", "e", "20:30", "status", "CONFIRMED",
                "tutor_id", tutorId, "tutor_name", "Gia Su A");

        Map<String, Object> data = service.learnerSchedule(LEARNER_EMAIL);

        assertEquals(List.of(Map.of("date", "2026-12-20", "startTime", "20:00", "endTime", "20:30",
                "status", "CONFIRMED", "tutorId", tutorId, "tutorName", "Gia Su A")), data.get("trials"));
        assertEquals(List.of(), data.get("weekly"));
    }

    @Test @DisplayName("UTCID04: Không có hồ sơ học viên hoặc chưa có lịch -> weekly và trials đều rỗng")
    void utcid04_empty() {
        // Tài khoản không có hồ sơ học viên -> danh sách rỗng, không truy vấn lịch
        {
            when(users.findByEmail(TUTOR_EMAIL)).thenReturn(Optional.of(tutorUser));
            when(learners.findByUser(tutorUser)).thenReturn(Optional.empty());
            assertEquals(Map.of("weekly", List.of(), "trials", List.of()), service.learnerSchedule(TUTOR_EMAIL));
            verifyNoInteractions(jdbc);
        }
        // Học viên chưa có lịch nào -> weekly và trials đều rỗng
        {
            asLearner();
            assertEquals(Map.of("weekly", List.of(), "trials", List.of()), service.learnerSchedule(LEARNER_EMAIL));
        }
    }
}
