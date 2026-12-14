package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit test luyện đề JLPT: Nộp bài - PracticeLearnerService.submit(learner, attemptId).
 * Chưa nộp thì chấm (đúng/sai từng câu, đếm câu đúng, ghi thời điểm nộp) rồi trả kết quả; đã nộp thì không chấm lại.
 * Trang kết quả (attempt) đã được giả lập để test chỉ kiểm tra bước nộp.
 */
class PracticeSubmitTest extends PracticeLearnerTestBase {
    private static final Map<String, Object> RESULT = Map.of("attemptId", ATTEMPT, "submitted", true, "correctCount", 2);

    @BeforeEach
    void resultPage() { doReturn(RESULT).when(service).attempt(LEARNER, ATTEMPT); }

    @Test @DisplayName("UTCID01: Submit an in-progress attempt before the deadline -> graded, submit time saved, result returned")
    void utcid01_submit() {
        attempt(LEARNER, now().plusMinutes(30), null);
        assertEquals(RESULT, service.submit(LEARNER, ATTEMPT));
        graded();
    }

    @Test @DisplayName("UTCID02: Submit an untimed attempt (retry wrong answers) -> graded, result returned")
    void utcid02_submitUntimed() {
        attempt(LEARNER, null, null);
        assertEquals(RESULT, service.submit(LEARNER, ATTEMPT));
        graded();
    }

    @Test @DisplayName("UTCID03: Submit clicked again (already submitted) -> not regraded, previous result returned")
    void utcid03_submitAgain() {
        attempt(LEARNER, now().plusMinutes(30), now().minusMinutes(1));
        assertEquals(RESULT, service.submit(LEARNER, ATTEMPT));
        notGraded();
    }

    @Test @DisplayName("UTCID04: Attempt belongs to another learner -> 404 'Không tìm thấy bài làm.', not graded")
    void utcid04_otherLearner() {
        attempt(OTHER_LEARNER, now().plusMinutes(30), null);
        assertEquals(ATTEMPT_MISSING, fails(404, () -> service.submit(LEARNER, ATTEMPT)).getMessage());
        notGraded();
    }

    @Test @DisplayName("UTCID05: Attempt does not exist -> 404, not graded")
    void utcid05_missingAttempt() {
        noAttempt();
        assertEquals(ATTEMPT_MISSING, fails(404, () -> service.submit(LEARNER, ATTEMPT)).getMessage());
        notGraded();
    }
}
