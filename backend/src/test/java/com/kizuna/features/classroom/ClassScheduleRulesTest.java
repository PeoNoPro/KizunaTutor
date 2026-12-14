package com.kizuna.features.classroom;

import com.kizuna.features.classroom.dto.ClassScheduleRequest;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.util.ClassScheduleRules;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FR-6.1.2 / FR-6.2.2 / FR-6.5.2: quy tắc một buổi học và danh sách buổi học hằng tuần (giá trị biên). */
class ClassScheduleRulesTest {

    private static ClassScheduleRequest slot(int day, String start, String end) {
        return new ClassScheduleRequest(day, LocalTime.parse(start), LocalTime.parse(end));
    }

    private static void assertScheduleError(Runnable call, String field, String messagePart) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ClassroomException.class, e ->
                assertThat(e.getFieldErrors()).hasEntrySatisfying(field, m -> assertThat(m).contains(messagePart)));
    }

    @ParameterizedTest(name = "buổi dài {0} phút bị từ chối")
    @ValueSource(ints = {30, 59, 121, 240})
    void sessionShorterThan60OrLongerThan120MinutesIsRejected(int minutes) {
        LocalTime start = LocalTime.of(8, 0);
        assertScheduleError(() -> ClassScheduleRules.validateSlot(new ClassScheduleRequest(3, start, start.plusMinutes(minutes))),
                ClassScheduleRules.FIELD, "60 phút đến 120 phút");
    }

    @Test
    void newTimesMustBeOnThe30MinuteStepButKeptOldTimesAreAccepted() {
        assertThatCode(() -> ClassScheduleRules.requireStep(ClassScheduleRules.FIELD, LocalTime.of(18, 0), LocalTime.of(19, 30)))
                .doesNotThrowAnyException();
        assertScheduleError(() -> ClassScheduleRules.requireStep(ClassScheduleRules.FIELD, LocalTime.of(18, 15), LocalTime.of(19, 30)),
                ClassScheduleRules.FIELD, "nấc 30 phút");
        assertScheduleError(() -> ClassScheduleRules.requireStep(ClassScheduleRules.SESSION_FIELD, LocalTime.of(18, 0), LocalTime.of(19, 5)),
                ClassScheduleRules.SESSION_FIELD, "19:05");

        // Lớp cũ có giờ lẻ 08:03–10:03: giữ nguyên giờ thì vẫn sửa được, đổi sang giờ lẻ khác thì bị chặn
        LocalTime oldStart = LocalTime.of(8, 3), oldEnd = LocalTime.of(10, 3);
        assertThatCode(() -> ClassScheduleRules.requireStep(ClassScheduleRules.FIELD, oldStart, oldEnd, oldStart, oldEnd))
                .doesNotThrowAnyException();
        assertThatCode(() -> ClassScheduleRules.requireStep(ClassScheduleRules.FIELD, oldStart, LocalTime.of(9, 30), oldStart, oldEnd))
                .doesNotThrowAnyException();
        assertScheduleError(() -> ClassScheduleRules.requireStep(ClassScheduleRules.FIELD, LocalTime.of(8, 7), oldEnd, oldStart, oldEnd),
                ClassScheduleRules.FIELD, "08:07");
    }

    @Test
    void movedOrExtraSessionFollowsTheSameDurationRuleButReportsOnTheSessionField() {
        LocalDate day = LocalDate.of(2026, 11, 24);
        assertThatCode(() -> ClassScheduleRules.validateSession(day, LocalTime.of(18, 0), LocalTime.of(20, 0)))
                .doesNotThrowAnyException();
        assertScheduleError(() -> ClassScheduleRules.validateSession(day, LocalTime.of(18, 0), LocalTime.of(18, 45)),
                ClassScheduleRules.SESSION_FIELD, "60 phút đến 120 phút");
        assertScheduleError(() -> ClassScheduleRules.validateSession(null, LocalTime.of(18, 0), LocalTime.of(19, 0)),
                ClassScheduleRules.SESSION_FIELD, "chọn ngày");
    }
}
