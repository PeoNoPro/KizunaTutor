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

}
