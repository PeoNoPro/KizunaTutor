package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test luyện đề JLPT: Bắt đầu làm bài - PracticeLearnerService.start(learner, body).
 * Chọn cấp độ, đề đã đăng và ít nhất một phần thi. Làm bài mới: thời gian = tổng số phút các phần đã chọn;
 * làm lại câu sai: chỉ câu có lần trả lời gần nhất bị sai, không tính giờ.
 */
class PracticeStartTest extends PracticeLearnerTestBase {
    /** Tham số truyền vào câu lấy danh sách câu hỏi (đề, các phần thi, [mã học viên khi làm lại câu sai]). */
    private final List<Object> questionQueryArgs = new ArrayList<>();
    private List<UUID> questionIds = List.of(Q1, Q2, Q3);

    @BeforeEach
    void publishedN3Exam() {
        exam(30, 70, 40);
        when(jdbc.queryForList(startsWith("SELECT q.question_id"), eq(UUID.class), any(Object[].class))).thenAnswer(call -> {
            var args = call.getArguments();
            questionQueryArgs.addAll(Arrays.asList(args).subList(2, args.length));
            return questionIds;
        });
    }

    /** Đề EXAM cấp N3 đã đăng, số phút từng phần: Từ vựng, Ngữ pháp – Đọc hiểu, Nghe. */
    private void exam(int vocab, int grammar, int listening) {
        when(jdbc.queryForList(startsWith("SELECT * FROM practice_exams WHERE exam_id=?"), eq(EXAM), eq("N3")))
                .thenReturn(List.of(Map.of("exam_id", EXAM, "minutes_vocab", vocab, "minutes_grammar", grammar, "minutes_listening", listening)));
    }

    private static Map<String, Object> body(Object level, Object examId, List<String> sections, boolean wrongOnly) {
        var b = new HashMap<String, Object>();
        b.put("level", level); b.put("examId", examId); b.put("sections", sections); b.put("wrongOnly", wrongOnly);
        return b;
    }

    private static Map<String, Object> body(List<String> sections) { return body("N3", EXAM.toString(), sections, false); }

    private Object[] insertedAttempt() {
        var rows = updates("INSERT INTO practice_attempts(");
        assertEquals(1, rows.size());
        return rows.get(0);   // [sql, attemptId, learner, level, mode, examId, sections, wrongOnly, questionCount, deadline]
    }

    private void nothingCreated() { assertTrue(updates.isEmpty(), "Không được tạo bài làm"); }

    private static void deadlineAbout(Object deadline, int minutes) {
        var expected = now().plusMinutes(minutes);
        assertTrue(Duration.between((OffsetDateTime) deadline, expected).abs().getSeconds() < 5, "Hạn nộp phải là bây giờ + " + minutes + " phút");
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Whole N3 exam (3 sections) -> attempt with 3 questions, deadline = 30 + 70 + 40 = 140 minutes, question order saved")
    void utcid01_wholeExam() {
        var result = service.start(LEARNER, body(List.of("VOCAB", "GRAMMAR_READING", "LISTENING")));

        var row = insertedAttempt();
        assertEquals(result.get("attemptId"), row[1]);
        assertEquals(LEARNER, row[2]);
        assertEquals("VOCAB,GRAMMAR_READING,LISTENING", row[6]);
        assertEquals(3, row[8]);
        deadlineAbout(row[9], 140);
        var answers = updates("INSERT INTO practice_attempt_answers");
        assertEquals(List.of(Q1, Q2, Q3), answers.stream().map(a -> a[2]).toList());
        assertEquals(List.of(0, 1, 2), answers.stream().map(a -> a[3]).toList());
    }

    @Test @DisplayName("UTCID02: Listening section only -> only Listening questions, deadline 40 minutes")
    void utcid02_listeningOnly() {
        service.start(LEARNER, body(List.of("LISTENING")));
        assertEquals(List.of(EXAM, "LISTENING"), questionQueryArgs);
        deadlineAbout(insertedAttempt()[9], 40);
    }

    @Test @DisplayName("UTCID03: Sections sent unordered and duplicated ('Listening', 'Vocabulary', 'Vocabulary') -> duplicates removed, exam order kept")
    void utcid03_sectionsDedupedAndOrdered() {
        service.start(LEARNER, body(List.of("LISTENING", "VOCAB", "VOCAB")));
        assertEquals("VOCAB,LISTENING", insertedAttempt()[6]);
        deadlineAbout(insertedAttempt()[9], 70);
    }

    @Test @DisplayName("UTCID04: Lower-case level with spaces (' n3 ') -> accepted as N3")
    void utcid04_levelNormalized() {
        service.start(LEARNER, body(" n3 ", EXAM.toString(), List.of("VOCAB"), false));
        assertEquals("N3", insertedAttempt()[3]);
    }

    @Test @DisplayName("UTCID05: Retry wrong answers -> only the learner's latest wrong answers, untimed")
    void utcid05_wrongOnly() {
        questionIds = List.of(Q2);
        service.start(LEARNER, body("N3", EXAM.toString(), List.of("VOCAB"), true));

        assertEquals(List.of(EXAM, "VOCAB", LEARNER), questionQueryArgs);
        var row = insertedAttempt();
        assertEquals(true, row[7]);
        assertEquals(1, row[8]);
        assertNull(row[9], "Làm lại câu sai không tính giờ");
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID06: Exam sets 0 minutes for every section (lower time boundary) -> untimed")
    void utcid06_zeroMinutes() {
        exam(0, 0, 0);
        service.start(LEARNER, body(List.of("VOCAB", "GRAMMAR_READING", "LISTENING")));
        assertNull(insertedAttempt()[9]);
    }

    @Test @DisplayName("UTCID07: Selection has exactly 1 question (lower boundary) -> attempt with 1 question created")
    void utcid07_singleQuestion() {
        questionIds = List.of(Q1);
        service.start(LEARNER, body(List.of("VOCAB")));
        assertEquals(1, insertedAttempt()[8]);
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID08: Level does not exist ('N6') -> 400 'Vui lòng chọn cấp độ.'")
    void utcid08_unknownLevel() {
        assertEquals("Vui lòng chọn cấp độ.", fails(400, () -> service.start(LEARNER, body("N6", EXAM.toString(), List.of("VOCAB"), false))).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID09: No section selected -> 400 'Vui lòng chọn ít nhất một phần thi.'")
    void utcid09_noSection() {
        assertEquals("Vui lòng chọn ít nhất một phần thi.", fails(400, () -> service.start(LEARNER, body(List.of()))).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID10: Section not in the exam ('SPEAKING') -> 400, treated as no section selected")
    void utcid10_unknownSection() {
        assertEquals("Vui lòng chọn ít nhất một phần thi.", fails(400, () -> service.start(LEARNER, body(List.of("SPEAKING")))).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID11: No exam selected (empty / invalid id) -> 400 'Vui lòng chọn đề.'")
    void utcid11_noExam() {
        assertEquals("Vui lòng chọn đề.", fails(400, () -> service.start(LEARNER, body("N3", "abc", List.of("VOCAB"), false))).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID12: Exam hidden or not in the selected level -> 404 'Đề không còn mở cho học viên.'")
    void utcid12_examNotOpen() {
        when(jdbc.queryForList(startsWith("SELECT * FROM practice_exams WHERE exam_id=?"), eq(EXAM), eq("N3"))).thenReturn(List.of());
        assertEquals("Đề không còn mở cho học viên.", fails(404, () -> service.start(LEARNER, body(List.of("VOCAB")))).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID13: Selected sections have no questions -> 409 'Chưa có câu hỏi phù hợp với lựa chọn này.'")
    void utcid13_noQuestions() {
        questionIds = List.of();
        assertEquals("Chưa có câu hỏi phù hợp với lựa chọn này.", fails(409, () -> service.start(LEARNER, body(List.of("LISTENING")))).getMessage());
        nothingCreated();
    }

    @Test @DisplayName("UTCID14: Retry wrong answers when there are none -> 409 'Bạn chưa có câu sai nào ở lựa chọn này…'")
    void utcid14_noWrongAnswers() {
        questionIds = List.of();
        assertEquals("Bạn chưa có câu sai nào ở lựa chọn này. Hãy làm bài mới trước.",
                fails(409, () -> service.start(LEARNER, body("N3", EXAM.toString(), List.of("VOCAB"), true))).getMessage());
        nothingCreated();
    }

    // ---------- Các cấp độ khác N3 (số phút chuẩn của từng cấp, PracticeExcel.DEFAULT_MINUTES) ----------

    /** Đề EXAM ở cấp level đã đăng, số phút từng phần: Từ vựng, Ngữ pháp – Đọc hiểu, Nghe. */
    private void examAt(String level, int vocab, int grammar, int listening) {
        when(jdbc.queryForList(startsWith("SELECT * FROM practice_exams WHERE exam_id=?"), eq(EXAM), eq(level)))
                .thenReturn(List.of(Map.of("exam_id", EXAM, "minutes_vocab", vocab, "minutes_grammar", grammar, "minutes_listening", listening)));
    }

    private static final List<String> ALL_SECTIONS = List.of("VOCAB", "GRAMMAR_READING", "LISTENING");

    @Test @DisplayName("UTCID15: Whole N1 exam (highest level, boundary) -> level N1 saved, deadline = 110 + 0 + 55 = 165 minutes")
    void utcid15_levelN1() {
        examAt("N1", 110, 0, 55);
        service.start(LEARNER, body("N1", EXAM.toString(), ALL_SECTIONS, false));
        var row = insertedAttempt();
        assertEquals("N1", row[3]);
        deadlineAbout(row[9], 165);
    }

    @Test @DisplayName("UTCID16: Whole N2 exam -> level N2 saved, deadline = 105 + 0 + 50 = 155 minutes")
    void utcid16_levelN2() {
        examAt("N2", 105, 0, 50);
        service.start(LEARNER, body("N2", EXAM.toString(), ALL_SECTIONS, false));
        var row = insertedAttempt();
        assertEquals("N2", row[3]);
        deadlineAbout(row[9], 155);
    }

    @Test @DisplayName("UTCID17: Whole N4 exam -> level N4 saved, deadline = 25 + 55 + 35 = 115 minutes")
    void utcid17_levelN4() {
        examAt("N4", 25, 55, 35);
        service.start(LEARNER, body("N4", EXAM.toString(), ALL_SECTIONS, false));
        var row = insertedAttempt();
        assertEquals("N4", row[3]);
        deadlineAbout(row[9], 115);
    }

    @Test @DisplayName("UTCID18: Whole N5 exam (lowest level, boundary) -> level N5 saved, deadline = 20 + 40 + 30 = 90 minutes")
    void utcid18_levelN5() {
        examAt("N5", 20, 40, 30);
        service.start(LEARNER, body("N5", EXAM.toString(), ALL_SECTIONS, false));
        var row = insertedAttempt();
        assertEquals("N5", row[3]);
        deadlineAbout(row[9], 90);
    }

    @Test @DisplayName("UTCID19: Level below the range ('N0') -> 400 'Vui lòng chọn cấp độ.'")
    void utcid19_levelN0() {
        assertEquals("Vui lòng chọn cấp độ.", fails(400, () -> service.start(LEARNER, body("N0", EXAM.toString(), List.of("VOCAB"), false))).getMessage());
        nothingCreated();
    }
}
