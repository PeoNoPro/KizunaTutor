package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test luyện đề JLPT: Lưu đáp án một câu - PracticeLearnerService.answer(learner, attemptId, questionId, body).
 * Lựa chọn 1–4 hoặc để trống; có thể đánh dấu xem lại. Bài đã nộp không sửa được.
 * Quá hạn (cộng 2 phút bù trễ mạng): tự chấm và nộp, trả "expired" thay vì báo lỗi để không mất kết quả chấm.
 */
class PracticeAnswerTest extends PracticeLearnerTestBase {

    private static Map<String, Object> choose(Integer chosen, boolean flagged) {
        var b = new HashMap<String, Object>();
        b.put("chosen", chosen); b.put("flagged", flagged);
        return b;
    }

    private Object[] savedAnswer() {
        var rows = updates("UPDATE practice_attempt_answers SET chosen=?");
        assertEquals(1, rows.size());
        return rows.get(0);   // [sql, chosen, flagged, chosen, attemptId, questionId]
    }

    private void notSaved() { assertTrue(updates("UPDATE practice_attempt_answers SET chosen=?").isEmpty()); }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Choose option 2 while time remains -> choice saved, returns saved = true")
    void utcid01_saveChoice() {
        attempt(LEARNER, now().plusMinutes(30), null);
        assertEquals(Map.of("saved", true), service.answer(LEARNER, ATTEMPT, Q1, choose(2, false)));
        var row = savedAnswer();
        assertEquals(2, row[1]); assertEquals(false, row[2]); assertEquals(ATTEMPT, row[4]); assertEquals(Q1, row[5]);
    }

    @Test @DisplayName("UTCID02: No choice but flagged for review -> flag saved, choice left empty")
    void utcid02_flagWithoutChoice() {
        attempt(LEARNER, now().plusMinutes(30), null);
        service.answer(LEARNER, ATTEMPT, Q1, choose(null, true));
        var row = savedAnswer();
        assertNull(row[1]); assertEquals(true, row[2]);
    }

    @Test @DisplayName("UTCID03: Untimed attempt (retry wrong answers) -> always saved")
    void utcid03_untimedAttempt() {
        attempt(LEARNER, null, null);
        assertEquals(Map.of("saved", true), service.answer(LEARNER, ATTEMPT, Q1, choose(3, false)));
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID04: Option 1 (lower boundary) -> saved")
    void utcid04_choice1() {
        attempt(LEARNER, now().plusMinutes(30), null);
        service.answer(LEARNER, ATTEMPT, Q1, choose(1, false));
        assertEquals(1, savedAnswer()[1]);
    }

    @Test @DisplayName("UTCID05: Option 4 (upper boundary) -> saved")
    void utcid05_choice4() {
        attempt(LEARNER, now().plusMinutes(30), null);
        service.answer(LEARNER, ATTEMPT, Q1, choose(4, false));
        assertEquals(4, savedAnswer()[1]);
    }

    @Test @DisplayName("UTCID06: Option 0 (below boundary) -> 400")
    void utcid06_choice0() {
        attempt(LEARNER, now().plusMinutes(30), null);
        assertEquals(INVALID, fails(400, () -> service.answer(LEARNER, ATTEMPT, Q1, choose(0, false))).getMessage());
        notSaved();
    }

    @Test @DisplayName("UTCID07: Option 5 (over boundary) -> 400")
    void utcid07_choice5() {
        attempt(LEARNER, now().plusMinutes(30), null);
        assertEquals(INVALID, fails(400, () -> service.answer(LEARNER, ATTEMPT, Q1, choose(5, false))).getMessage());
        notSaved();
    }

    @Test @DisplayName("UTCID08: 1 minute past deadline but within the 2-minute network grace (boundary) -> still saved")
    void utcid08_withinGrace() {
        attempt(LEARNER, now().minusMinutes(1), null);
        assertEquals(Map.of("saved", true), service.answer(LEARNER, ATTEMPT, Q1, choose(2, false)));
        notGraded();
    }

    @Test @DisplayName("UTCID09: Past deadline beyond the 2-minute grace (over boundary) -> graded and submitted automatically, returns expired, new answer not saved")
    void utcid09_expired() {
        attempt(LEARNER, now().minusMinutes(3), null);
        var result = service.answer(LEARNER, ATTEMPT, Q1, choose(2, false));
        assertEquals(true, result.get("expired"));
        assertEquals("Đã hết giờ làm bài, hệ thống đã tự nộp.", result.get("message"));
        graded();
        notSaved();
    }

    @Test @DisplayName("UTCID14: Exam hidden while the attempt is in progress -> graded and submitted, returns expired with hidden-exam message, answer not saved")
    void utcid14_hiddenExam() {
        attempt(LEARNER, now().plusMinutes(30), null);
        examOpen(false);
        var result = service.answer(LEARNER, ATTEMPT, Q1, choose(2, false));
        assertEquals(true, result.get("expired"));
        assertEquals("Đề này đã bị ẩn nên không làm tiếp được, hệ thống đã nộp các câu bạn đã làm.", result.get("message"));
        graded();
        notSaved();
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID10: Attempt already submitted -> 409 'Bài đã nộp, không sửa đáp án được nữa.'")
    void utcid10_alreadySubmitted() {
        attempt(LEARNER, now().plusMinutes(30), now().minusMinutes(1));
        assertEquals("Bài đã nộp, không sửa đáp án được nữa.", fails(409, () -> service.answer(LEARNER, ATTEMPT, Q1, choose(2, false))).getMessage());
        notSaved();
    }

    @Test @DisplayName("UTCID11: Attempt belongs to another learner -> 404 'Không tìm thấy bài làm.'")
    void utcid11_otherLearner() {
        attempt(OTHER_LEARNER, now().plusMinutes(30), null);
        assertEquals(ATTEMPT_MISSING, fails(404, () -> service.answer(LEARNER, ATTEMPT, Q1, choose(2, false))).getMessage());
        notSaved();
    }

    @Test @DisplayName("UTCID12: Attempt does not exist -> 404")
    void utcid12_missingAttempt() {
        noAttempt();
        assertEquals(ATTEMPT_MISSING, fails(404, () -> service.answer(LEARNER, ATTEMPT, Q1, choose(2, false))).getMessage());
        notSaved();
    }

    @Test @DisplayName("UTCID13: Question not in this attempt -> 404")
    void utcid13_questionNotInAttempt() {
        attempt(LEARNER, now().plusMinutes(30), null);
        when(jdbc.update(startsWith("UPDATE practice_attempt_answers SET chosen=?"), any(Object[].class))).thenReturn(0);
        fails(404, () -> service.answer(LEARNER, ATTEMPT, Q3, choose(2, false)));
    }
}
