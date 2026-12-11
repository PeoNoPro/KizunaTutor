package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test luyện đề JLPT: Mở bài làm - PracticeLearnerService.attempt(learner, attemptId).
 * Spec 013: FR-015 / SC-003 trước khi nộp không trả đáp án đúng, giải thích, lời thoại; FR-014 sau khi nộp có điểm từng phần;
 * SC-004 mở lại bài đã quá hạn thì tự chấm đúng một lần; SC-005 chỉ chủ bài xem được (người khác nhận 404);
 * FR-017 file nghe phát qua đường dẫn có chữ ký.
 */
class PracticeAttemptViewTest extends PracticeLearnerTestBase {
    private static final UUID AUDIO = UUID.fromString("00000000-0000-0000-0000-0000000000f1");

    @BeforeEach
    void twoQuestions() {
        when(jdbc.queryForList(startsWith("SELECT question_id,position,chosen,flagged,is_correct"), eq(ATTEMPT))).thenReturn(List.of(
                answer(Q1, 0, 2, true), answer(Q2, 1, null, false)));
        when(jdbc.queryForList(contains("FROM practice_questions q JOIN practice_mondai m"), eq(Q1), eq(Q2))).thenReturn(List.of(
                question(Q1, "VOCAB"), question(Q2, "LISTENING")));
    }

    private static Map<String, Object> answer(UUID q, int position, Integer chosen, boolean correct) {
        var a = new HashMap<String, Object>();
        a.put("question_id", q); a.put("position", position); a.put("chosen", chosen); a.put("flagged", false); a.put("is_correct", correct);
        return a;
    }

    private static Map<String, Object> question(UUID q, String section) {
        var r = new HashMap<String, Object>();
        r.put("question_id", q); r.put("exam_id", EXAM); r.put("section", section); r.put("stem", "いえの {前|まえ}で");
        r.put("options", "[\"こうじ\",\"こうじょう\",\"くじ\",\"くじょう\"]"); r.put("correct", 1);
        r.put("explanation", "工事 đọc là こうじ."); r.put("script", "男の人と女の人が話しています。"); r.put("audio_file_id", AUDIO);
        return r;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> questions(Map<String, Object> view) { return (List<Map<String, Object>>) view.get("questions"); }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Bài đang làm, còn giờ -> trả câu hỏi, lựa chọn, đáp án đã chọn; KHÔNG trả đáp án đúng, giải thích, lời thoại")
    void utcid01_inProgressHidesAnswers() {
        attempt(LEARNER, now().plusMinutes(30), null);

        var view = service.attempt(LEARNER, ATTEMPT);

        var q1 = questions(view).get(0);
        assertEquals(List.of("こうじ", "こうじょう", "くじ", "くじょう"), q1.get("options"));
        assertEquals(2, q1.get("chosen"));
        for (String hidden : List.of("correct", "explanation", "script", "isCorrect")) assertFalse(q1.containsKey(hidden), hidden);
        assertFalse(view.containsKey("sectionScores"));
        assertEquals(false, view.get("submitted"));
        notGraded();
    }

    @Test @DisplayName("UTCID02: Bài đã nộp -> trả đáp án đúng, giải thích, lời thoại, đúng/sai từng câu và điểm từng phần")
    void utcid02_submittedShowsAnswers() {
        attempt(LEARNER, now().minusMinutes(10), now().minusMinutes(15));

        var view = service.attempt(LEARNER, ATTEMPT);

        var q1 = questions(view).get(0);
        assertEquals(1, q1.get("correct"));
        assertEquals("工事 đọc là こうじ.", q1.get("explanation"));
        assertEquals(true, q1.get("isCorrect"));
        assertTrue(view.containsKey("sectionScores"));
        assertEquals(true, view.get("submitted"));
    }

    @Test @DisplayName("UTCID03: Câu phần Nghe -> có đường dẫn file nghe có chữ ký và hạn dùng")
    void utcid03_signedAudioLink() {
        attempt(LEARNER, now().plusMinutes(30), null);
        @SuppressWarnings("unchecked") var audio = (Map<String, Object>) questions(service.attempt(LEARNER, ATTEMPT)).get(1).get("audio");
        assertTrue(audio.get("url").toString().matches("/practice/media/" + AUDIO + "\\?exp=\\d+&sig=.+"), audio.get("url").toString());
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID04: Hết giờ 1 phút nhưng còn trong 2 phút bù (biên) -> vẫn là bài đang làm, chưa chấm")
    void utcid04_withinGrace() {
        attempt(LEARNER, now().minusMinutes(1), null);
        assertEquals(false, service.attempt(LEARNER, ATTEMPT).get("submitted"));
        notGraded();
    }

    @Test @DisplayName("UTCID05: Mở lại bài đã quá hạn quá 2 phút bù (vượt biên) -> tự chấm và nộp, trả kết quả")
    void utcid05_expiredGradedOnOpen() {
        var open = new HashMap<String, Object>(Map.of("attempt_id", ATTEMPT, "learner_id", LEARNER, "sections", "VOCAB", "exam_id", EXAM,
                "deadline_at", now().minusMinutes(5)));
        var graded = new HashMap<>(open);
        graded.put("submitted_at", now());
        when(jdbc.queryForList(startsWith("SELECT * FROM practice_attempts WHERE attempt_id=?"), eq(ATTEMPT))).thenReturn(List.of(open), List.of(graded));

        var view = service.attempt(LEARNER, ATTEMPT);

        graded();
        assertEquals(true, view.get("submitted"));
        assertTrue(questions(view).get(0).containsKey("correct"));
    }

    @Test @DisplayName("UTCID08: Đề bị học vụ ẩn khi bài còn đang làm -> tự chấm và nộp, trả examOpen=false để trang không cho luyện tiếp")
    void utcid08_hiddenExamGradedOnOpen() {
        var open = new HashMap<String, Object>(Map.of("attempt_id", ATTEMPT, "learner_id", LEARNER, "sections", "VOCAB", "exam_id", EXAM));
        open.put("deadline_at", now().plusMinutes(30));
        var graded = new HashMap<>(open);
        graded.put("submitted_at", now());
        when(jdbc.queryForList(startsWith("SELECT * FROM practice_attempts WHERE attempt_id=?"), eq(ATTEMPT))).thenReturn(List.of(open), List.of(graded));
        examOpen(false);

        var view = service.attempt(LEARNER, ATTEMPT);

        graded();
        assertEquals(true, view.get("submitted"));
        assertEquals(false, view.get("examOpen"));
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID06: Bài làm của học viên khác -> 404 'Không tìm thấy bài làm.', không lộ nội dung")
    void utcid06_otherLearner() {
        attempt(OTHER_LEARNER, now().plusMinutes(30), null);
        assertEquals(ATTEMPT_MISSING, fails(404, () -> service.attempt(LEARNER, ATTEMPT)).getMessage());
        verify(jdbc, never()).queryForList(startsWith("SELECT question_id,position"), any(Object[].class));
    }

    @Test @DisplayName("UTCID07: Bài làm không tồn tại -> 404")
    void utcid07_missingAttempt() {
        noAttempt();
        assertEquals(ATTEMPT_MISSING, fails(404, () -> service.attempt(LEARNER, ATTEMPT)).getMessage());
    }
}
