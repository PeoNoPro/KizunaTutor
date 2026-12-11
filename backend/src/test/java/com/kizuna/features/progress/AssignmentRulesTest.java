package com.kizuna.features.progress;

import com.kizuna.features.progress.dto.SubmissionState;
import com.kizuna.features.progress.entity.AssignmentSubmission;
import com.kizuna.features.progress.util.AssignmentRules;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static com.kizuna.features.progress.ProgressTestData.NOW;
import static org.assertj.core.api.Assertions.assertThat;

class AssignmentRulesTest {

    private static final OffsetDateTime FUTURE = NOW.plusDays(1);
    private static final OffsetDateTime PAST = NOW.minusDays(1);

    @Test
    void gradeOnlyAfterDeadlineOnceWithSubmission() {
        assertThat(AssignmentRules.canGrade(FUTURE, NOW, true, false, false)).isFalse();
        assertThat(AssignmentRules.canGrade(PAST, NOW, true, false, false)).isTrue();
        assertThat(AssignmentRules.canGrade(PAST, NOW, false, false, false)).isFalse();
        assertThat(AssignmentRules.canGrade(PAST, NOW, true, true, false)).isFalse();
        assertThat(AssignmentRules.canGrade(null, NOW, true, false, false)).isTrue();
    }


    @org.junit.jupiter.api.Test
    void completedClassOnlyTakesWorkBeforeDue() {
        java.time.OffsetDateTime now = java.time.OffsetDateTime.parse("2026-12-22T10:00:00+07:00");
        // Lớp đang học: theo hạn nộp và "Cho phép nộp muộn"; lớp đã đóng (chỉ xem) thì khóa
        org.assertj.core.api.Assertions.assertThat(AssignmentRules.learnerCanWork(now.minusDays(1), now, true, false, false)).isTrue();
        org.assertj.core.api.Assertions.assertThat(AssignmentRules.learnerCanWork(now.plusDays(1), now, true, true, false)).isFalse();
        // Lớp đã hoàn thành: còn hạn thì nhận, quá hạn không nhận nộp muộn, không có hạn thì đóng
        org.assertj.core.api.Assertions.assertThat(AssignmentRules.learnerCanWork(now.plusDays(1), now, true, true, true)).isTrue();
        org.assertj.core.api.Assertions.assertThat(AssignmentRules.learnerCanWork(now.minusDays(1), now, true, true, true)).isFalse();
        org.assertj.core.api.Assertions.assertThat(AssignmentRules.learnerCanWork(null, now, true, true, true)).isFalse();
    }
}
