package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test quản lý đề luyện thi: Sửa một câu hỏi - PracticeAdminService.updateQuestion(examId, questionId, body).
 * Mỗi câu 2–4 lựa chọn không trống; Từ vựng, Ngữ pháp – Đọc hiểu đủ 4 lựa chọn, Nghe 3 hoặc 4; câu hỏi và lựa chọn
 * của Từ vựng, Ngữ pháp – Đọc hiểu phải có chữ Nhật (câu điền đoạn văn được ghi "（ 41 ）"); đáp án là số thứ tự một lựa chọn; câu hỏi và giải thích tối đa 5000 ký tự;
 * cú pháp furigana {chữ|cách đọc} và gạch chân __…__ phải đúng. Đề đã có học viên làm: chỉ sửa được phần Giải thích
 * (bài đã nộp phải khớp với đề học viên đã làm). Phải gửi phiên bản đề đang xem.
 */
class PracticeQuestionEditTest extends PracticeAdminTestBase {
    private static final String OPTIONS_RULE = "Mỗi câu cần 2–4 lựa chọn, không để trống lựa chọn nào.";
    private static final String ANSWER_RULE = "Đáp án phải là số thứ tự của một lựa chọn.";
    private static final String USED_RULE = "Đề đã có học viên làm nên chỉ sửa được phần Giải thích. Cần đổi nội dung khác thì hãy tạo đề mới.";
    private Map<String, Object> body;

    /** Câu QUESTION thuộc phần Từ vựng, hiện có 4 lựa chọn, đáp án đúng là 1. */
    @BeforeEach
    void currentQuestion() {
        exam("PUBLISHED", null);
        inSection("VOCAB");
        body = new HashMap<>();
        body.put("version", VERSION); body.put("stem", "いえの {前|まえ}で __工事__を しています。");
        body.put("options", List.of("こうじ", "こうじょう", "くじ", "くじょう")); body.put("correct", 1);
        body.put("explanation", "工事 đọc là こうじ."); body.put("script", null);
    }

    /** Câu QUESTION hiện có (4 lựa chọn, đáp án 1) thuộc phần thi {@code section}. */
    private void inSection(String section) {
        when(jdbc.queryForList(startsWith("SELECT question_id,correct"), eq(QUESTION), eq(EXAM)))
                .thenReturn(List.of(Map.of("question_id", QUESTION, "correct", 1, "stem", "いえの {前|まえ}で __工事__を しています。",
                        "options", "[\"こうじ\", \"こうじょう\", \"くじ\", \"くじょう\"]", "section", section)));   // script trong DB là NULL
    }

    /** Tham số của lệnh UPDATE practice_questions: [stem, options (JSON), correct, explanation, script, questionId]. */
    private List<Object> saved() { return written("UPDATE practice_questions"); }

    private String rejected(int status) {
        String message = fails(status, () -> service.updateQuestion(EXAM, QUESTION, body)).getMessage();
        nothingWritten();
        return message;
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Exam not attempted yet: edit content and change correct answer 1 -> 2 -> saved, exam version increased")
    void utcid01_editUnusedExam() {
        body.put("correct", 2);
        assertEquals(DETAIL, service.updateQuestion(EXAM, QUESTION, body));
        var args = saved();
        assertEquals("[\"こうじ\",\"こうじょう\",\"くじ\",\"くじょう\"]", args.get(1));
        assertEquals(2, args.get(2));
        verify(jdbc).update(startsWith("UPDATE practice_exams SET updated_at=now(),version=version+1"), eq(EXAM));
    }

    @Test @DisplayName("UTCID02: Exam already attempted: only the explanation changed -> saved")
    void utcid02_editExplanationOfUsedExam() {
        used(30);
        body.put("explanation", "Sửa lại giải thích.");
        service.updateQuestion(EXAM, QUESTION, body);
        assertEquals("Sửa lại giải thích.", saved().get(3));
    }

    @Test @DisplayName("UTCID03: Options with leading/trailing spaces -> trimmed options saved")
    void utcid03_optionsTrimmed() {
        body.put("options", List.of("  こうじ ", "こうじょう", "くじ", "くじょう"));
        service.updateQuestion(EXAM, QUESTION, body);
        assertTrue(saved().get(1).toString().startsWith("[\"こうじ\","));
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID04: Listening question with exactly 3 options (lower boundary), options are picture numbers -> saved")
    void utcid04_listeningThreeOptions() {
        inSection("LISTENING");
        body.put("stem", null); body.put("options", List.of("1", "2", "3"));
        service.updateQuestion(EXAM, QUESTION, body);
        assertEquals("[\"1\",\"2\",\"3\"]", saved().get(1));
    }

    @Test @DisplayName("UTCID05: Only 1 option (below boundary) -> 400 'Mỗi câu cần 2–4 lựa chọn…'")
    void utcid05_oneOption() {
        body.put("options", List.of("こうじ"));
        assertEquals(OPTIONS_RULE, rejected(400));
    }

    @Test @DisplayName("UTCID06: 5 options (over boundary) -> 400")
    void utcid06_fiveOptions() {
        body.put("options", List.of("a", "b", "c", "d", "e"));
        assertEquals(OPTIONS_RULE, rejected(400));
    }

    @Test @DisplayName("UTCID07: Correct answer equals the number of options (4/4, upper boundary) -> saved")
    void utcid07_lastOptionCorrect() {
        body.put("correct", 4);
        service.updateQuestion(EXAM, QUESTION, body);
        assertEquals(4, saved().get(2));
    }

    @Test @DisplayName("UTCID08: Correct answer 0 (below boundary) -> 400 'Đáp án phải là số thứ tự của một lựa chọn.'")
    void utcid08_answer0() {
        body.put("correct", 0);
        assertEquals(ANSWER_RULE, rejected(400));
    }

    @Test @DisplayName("UTCID09: Correct answer 4 with only 3 options (over boundary), listening question -> 400")
    void utcid09_answerBeyondOptions() {
        inSection("LISTENING");
        body.put("options", List.of("1", "2", "3")); body.put("correct", 4);
        assertEquals(ANSWER_RULE, rejected(400));
    }

    @Test @DisplayName("UTCID10: Question exactly 5000 characters (upper boundary) -> saved")
    void utcid10_stem5000() {
        body.put("stem", "あ".repeat(5000));
        service.updateQuestion(EXAM, QUESTION, body);
        assertEquals("あ".repeat(5000), saved().get(0));
    }

    @Test @DisplayName("UTCID11: Question 5001 characters (over boundary) -> 400 'Câu hỏi tối đa 5000 ký tự.'")
    void utcid11_stem5001() {
        body.put("stem", "あ".repeat(5001));
        assertEquals("Câu hỏi tối đa 5000 ký tự.", rejected(400));
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID12: An empty option -> 400 'Mỗi câu cần 2–4 lựa chọn…'")
    void utcid12_blankOption() {
        body.put("options", List.of("こうじ", "  ", "くじ", "くじょう"));
        assertEquals(OPTIONS_RULE, rejected(400));
    }

    @Test @DisplayName("UTCID13: Wrong furigana syntax ('{前まえ}' missing |) -> 400 'Sai cú pháp: furigana phải có dạng {chữ|cách đọc}.'")
    void utcid13_badFurigana() {
        body.put("stem", "いえの {前まえ}で");
        assertEquals("Sai cú pháp: furigana phải có dạng {chữ|cách đọc}.", rejected(400));
    }

    @Test @DisplayName("UTCID14: Missing one __ of an underline -> 400 'Sai cú pháp: thiếu một cặp __ của phần gạch chân.'")
    void utcid14_badUnderline() {
        body.put("explanation", "__工事 đọc là こうじ.");
        assertEquals("Sai cú pháp: thiếu một cặp __ của phần gạch chân.", rejected(400));
    }

    @Test @DisplayName("UTCID15: Exam already attempted, correct answer changed -> 409, not saved")
    void utcid15_changeAnswerOfUsedExam() {
        used(30);
        body.put("correct", 2);
        assertEquals(USED_RULE, rejected(409));
    }

    @Test @DisplayName("UTCID16: Exam already attempted, options reduced from 4 to 3 -> 409, not saved")
    void utcid16_changeOptionCountOfUsedExam() {
        used(30);
        body.put("options", List.of("こうじ", "こうじょう", "くじ"));
        assertEquals(USED_RULE, rejected(409));
    }

    @Test @DisplayName("UTCID19: Exam already attempted, question text changed -> 409, not saved")
    void utcid19_changeStemOfUsedExam() {
        used(30);
        body.put("stem", "Câu hỏi khác");
        assertEquals(USED_RULE, rejected(409));
    }

    @Test @DisplayName("UTCID20: Exam already attempted, one option's text changed -> 409, not saved")
    void utcid20_changeOptionTextOfUsedExam() {
        used(30);
        body.put("options", List.of("こうじ", "khác", "くじ", "くじょう"));
        assertEquals(USED_RULE, rejected(409));
    }

    @Test @DisplayName("UTCID21: Exam already attempted, listening script added -> 409, not saved")
    void utcid21_changeScriptOfUsedExam() {
        used(30);
        body.put("script", "Lời thoại mới");
        assertEquals(USED_RULE, rejected(409));
    }

    @Test @DisplayName("UTCID22: Exam already attempted, removing an image -> 409, not saved")
    void utcid22_changeImageOfUsedExam() {
        used(30);
        assertEquals(USED_RULE, fails(409, () -> service.setImage(UUID.randomUUID(), EXAM, QUESTION, "question", null)).getMessage());
        nothingWritten();
    }

    @Test @DisplayName("UTCID17: Someone else just edited the exam (stale version) -> 409")
    void utcid17_staleVersion() {
        body.put("version", VERSION - 1);
        assertEquals(CONFLICT, rejected(409));
    }

    @Test @DisplayName("UTCID23: Vocabulary question with only 3 options -> 400 'Câu phần Từ vựng và Ngữ pháp – Đọc hiểu cần đủ 4 lựa chọn.'")
    void utcid23_vocabThreeOptions() {
        body.put("options", List.of("こうじ", "こうじょう", "くじ")); body.put("correct", 1);
        assertEquals("Câu phần Từ vựng và Ngữ pháp – Đọc hiểu cần đủ 4 lựa chọn.", rejected(400));
    }

    @Test @DisplayName("UTCID24: Listening question with only 2 options -> 400 'Câu phần Nghe cần 3 hoặc 4 lựa chọn.'")
    void utcid24_listeningTwoOptions() {
        inSection("LISTENING");
        body.put("options", List.of("1", "2"));
        assertEquals("Câu phần Nghe cần 3 hoặc 4 lựa chọn.", rejected(400));
    }

    @Test @DisplayName("UTCID25: Vocabulary question text is only digits '1234' -> 400 'Câu hỏi phải viết bằng tiếng Nhật…'")
    void utcid25_stemDigitsOnly() {
        body.put("stem", "1234");
        assertEquals("Câu hỏi phải viết bằng tiếng Nhật (có hiragana, katakana hoặc kanji).", rejected(400));
    }

    @Test @DisplayName("UTCID26: Vocabulary option 3 is not Japanese ('abc') -> 400 'Lựa chọn 3 phải viết bằng tiếng Nhật…'")
    void utcid26_optionNotJapanese() {
        body.put("options", List.of("こうじ", "こうじょう", "abc", "くじょう"));
        assertEquals("Lựa chọn 3 phải viết bằng tiếng Nhật (có hiragana, katakana hoặc kanji).", rejected(400));
    }

    @Test @DisplayName("UTCID27: Passage gap question '（ 41 ）' (blank number only) -> saved")
    void utcid27_blankNumberStem() {
        body.put("stem", "（ 41 ）");
        service.updateQuestion(EXAM, QUESTION, body);
        assertEquals("（ 41 ）", saved().get(0));
    }

    @Test @DisplayName("UTCID18: Question not in this exam -> 404")
    void utcid18_questionNotInExam() {
        when(jdbc.queryForList(startsWith("SELECT question_id,correct"), eq(QUESTION), eq(EXAM))).thenReturn(List.of());
        assertEquals(MISSING, rejected(404));
    }
}
