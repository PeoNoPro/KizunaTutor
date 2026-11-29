package com.kizuna.features.practice.unit;

import com.kizuna.features.practice.service.PracticeExcel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Quy tắc kiểm tra bổ sung của quản lý đề luyện thi:
 * lựa chọn trong một câu không được trùng nhau; tháng thi từ 2000-01 đến tháng hiện tại; câu báo lỗi nói rõ ô nào.
 */
class PracticeValidationRulesTest extends PracticeAdminTestBase {
    private static final YearMonth NOW = YearMonth.now(ZoneId.of("Asia/Ho_Chi_Minh"));

    // ---------- Hàm dùng chung (Excel và giao diện) ----------

    @Test @DisplayName("Lựa chọn trùng (không phân biệt hoa/thường, khoảng trắng thừa) -> báo lựa chọn nào trùng lựa chọn nào")
    void duplicateOptions() {
        assertEquals("Lựa chọn 3 trùng với Lựa chọn 1.", PracticeExcel.duplicateOptionError(List.of("Apple", "Orange", "  apple ")));
        assertEquals("Lựa chọn 2 trùng với Lựa chọn 1.", PracticeExcel.duplicateOptionError(List.of("がっこう", "がっこう")));
        assertEquals("Lựa chọn 2 trùng với Lựa chọn 1.", PracticeExcel.duplicateOptionError(List.of("a  b", "A b")));
    }

    @Test @DisplayName("Lựa chọn khác nhau, hoặc ô trống -> không báo trùng")
    void distinctOptions() {
        assertNull(PracticeExcel.duplicateOptionError(List.of("こうじ", "こうじょう", "くじ", "くじょう")));
        assertNull(PracticeExcel.duplicateOptionError(Arrays.asList("1", "", null, "2")));
    }

    @Test @DisplayName("Tháng thi: biên 2000-01 và tháng hiện tại hợp lệ; trước 2000 hoặc sau tháng hiện tại bị từ chối; để trống hợp lệ")
    void examMonthRange() {
        assertNull(PracticeExcel.examMonthError(LocalDate.of(2000, 1, 1)));
        assertNull(PracticeExcel.examMonthError(NOW.atDay(1)));
        assertNull(PracticeExcel.examMonthError(null));
        assertEquals("Tháng thi phải từ 2000-01 đến tháng hiện tại (" + NOW + ").", PracticeExcel.examMonthError(LocalDate.of(1999, 12, 1)));
        assertNotNull(PracticeExcel.examMonthError(NOW.plusMonths(1).atDay(1)));
    }

    // ---------- Sửa câu hỏi ----------

    private Map<String, Object> question;

    @BeforeEach
    void currentQuestion() {
        exam("DRAFT", null);
        when(jdbc.queryForList(startsWith("SELECT question_id,correct"), eq(QUESTION), eq(EXAM)))
                .thenReturn(List.of(Map.of("question_id", QUESTION, "correct", 1, "stem", "câu",
                        "options", "[\"こうじ\", \"こうじょう\", \"くじ\", \"くじょう\"]")));
        question = new HashMap<>();
        question.put("version", VERSION); question.put("stem", "câu");
        question.put("options", List.of("こうじ", "こうじょう", "くじ", "くじょう")); question.put("correct", 1);
    }

    @Test @DisplayName("Sửa câu: hai lựa chọn giống nhau -> 400 'Lựa chọn 4 trùng với Lựa chọn 2.', không ghi gì")
    void questionDuplicateOptions() {
        question.put("options", List.of("こうじ", "こうじょう", "くじ", "こうじょう "));
        assertEquals("Lựa chọn 4 trùng với Lựa chọn 2.", fails(400, () -> service.updateQuestion(EXAM, QUESTION, question)).getMessage());
        nothingWritten();
    }

    @Test @DisplayName("Sửa câu: giải thích quá 5000 ký tự -> câu báo nói rõ ô Giải thích")
    void questionExplanationTooLong() {
        question.put("explanation", "a".repeat(5001));
        assertEquals("Giải thích tối đa 5000 ký tự.", fails(400, () -> service.updateQuestion(EXAM, QUESTION, question)).getMessage());
        nothingWritten();
    }

    // ---------- Sửa thông tin đề ----------

    private Map<String, Object> info(String month) {
        var body = new HashMap<String, Object>();
        body.put("version", VERSION); body.put("title", "Đề N3 tháng 12/2024"); body.put("level", "N3"); body.put("examMonth", month);
        body.put("minutesVocab", 30); body.put("minutesGrammar", 70); body.put("minutesListening", 40);
        return body;
    }

    @Test @DisplayName("Sửa đề: tháng thi sau tháng hiện tại -> 400, không ghi gì")
    void infoFutureMonth() {
        var message = fails(400, () -> service.updateInfo(EXAM, info(NOW.plusMonths(1).toString()))).getMessage();
        assertTrue(message.startsWith("Tháng thi phải từ 2000-01"), message);
        nothingWritten();
    }

    @Test @DisplayName("Sửa đề: tháng thi trước 2000 -> 400")
    void infoTooOldMonth() {
        fails(400, () -> service.updateInfo(EXAM, info("1999-07")));
        nothingWritten();
    }

    @Test @DisplayName("Sửa đề: nguồn đề quá 300 ký tự -> câu báo nói rõ ô Nguồn đề")
    void infoSourceTooLong() {
        var body = info("2024-07"); body.put("source", "a".repeat(301));
        assertEquals("Nguồn đề tối đa 300 ký tự.", fails(400, () -> service.updateInfo(EXAM, body)).getMessage());
    }
}
