package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test quản lý đề luyện thi: Sửa thông tin đề - PracticeAdminService.updateInfo(examId, body).
 * Tiêu đề bắt buộc (tối đa 200 ký tự), cấp độ N5–N1, tháng thi dạng YYYY-MM, nguồn tối đa 300 ký tự, số phút mỗi phần 0–300.
 * Đề đã có học viên làm thì không đổi cấp độ. Phải gửi phiên bản đề đang xem.
 */
class PracticeExamInfoTest extends PracticeAdminTestBase {
    private Map<String, Object> body;

    @BeforeEach
    void validBody() {
        exam("DRAFT", null);
        body = new HashMap<>();
        body.put("version", VERSION); body.put("title", "Đề N3 tháng 12/2024"); body.put("level", "N3"); body.put("examMonth", "2024-12");
        body.put("source", "JLPT chính thức"); body.put("minutesVocab", 30); body.put("minutesGrammar", 70); body.put("minutesListening", 40);
    }

    /** Tham số của lệnh UPDATE practice_exams: [title, level, month, source, phút Từ vựng, phút Ngữ pháp, phút Nghe, examId]. */
    private List<Object> saved() { return written("UPDATE practice_exams SET title=?"); }

    private String rejected(int status) {
        String message = fails(status, () -> service.updateInfo(EXAM, body)).getMessage();
        nothingWritten();
        return message;
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Sửa tiêu đề, tháng thi, nguồn, số phút -> lưu, tháng lưu là ngày 1 của tháng")
    void utcid01_updateInfo() {
        assertEquals(DETAIL, service.updateInfo(EXAM, body));
        assertEquals(List.of("Đề N3 tháng 12/2024", "N3", LocalDate.of(2024, 12, 1), "JLPT chính thức", 30, 70, 40, EXAM), saved());
    }

    @Test @DisplayName("UTCID02: Đổi cấp độ N3 -> N2 khi đề chưa ai làm -> lưu được")
    void utcid02_changeLevelUnused() {
        body.put("level", "n2");
        service.updateInfo(EXAM, body);
        assertEquals("N2", saved().get(1));
    }

    @Test @DisplayName("UTCID03: Bỏ trống tháng thi và nguồn -> lưu tháng, nguồn là trống")
    void utcid03_optionalFieldsEmpty() {
        body.put("examMonth", ""); body.put("source", "  ");
        service.updateInfo(EXAM, body);
        var args = saved();
        assertNull(args.get(2)); assertNull(args.get(3));
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID04: Số phút 0 (biên dưới, không tính giờ phần đó) -> hợp lệ")
    void utcid04_minutes0() {
        body.put("minutesListening", 0);
        service.updateInfo(EXAM, body);
        assertEquals(0, saved().get(6));
    }

    @Test @DisplayName("UTCID05: Số phút 300 (biên trên) -> hợp lệ")
    void utcid05_minutes300() {
        body.put("minutesVocab", 300);
        service.updateInfo(EXAM, body);
        assertEquals(300, saved().get(4));
    }

    @Test @DisplayName("UTCID06: Số phút 301 (vượt biên) -> 400 'Số phút phải từ 0 đến 300.'")
    void utcid06_minutes301() {
        body.put("minutesVocab", 301);
        assertEquals("Số phút phải từ 0 đến 300.", rejected(400));
    }

    @Test @DisplayName("UTCID07: Số phút -1 (dưới biên) -> 400")
    void utcid07_minutesNegative() {
        body.put("minutesGrammar", -1);
        assertEquals("Số phút phải từ 0 đến 300.", rejected(400));
    }

    @Test @DisplayName("UTCID08: Tiêu đề đúng 200 ký tự (biên trên) -> hợp lệ")
    void utcid08_title200() {
        body.put("title", "a".repeat(200));
        service.updateInfo(EXAM, body);
        assertEquals("a".repeat(200), saved().get(0));
    }

    @Test @DisplayName("UTCID09: Tiêu đề 201 ký tự (vượt biên) -> 400 'Nội dung tối đa 200 ký tự.'")
    void utcid09_title201() {
        body.put("title", "a".repeat(201));
        assertEquals("Nội dung tối đa 200 ký tự.", rejected(400));
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID10: Tiêu đề để trống -> 400 'Vui lòng nhập đủ thông tin bắt buộc.'")
    void utcid10_blankTitle() {
        body.put("title", "   ");
        assertEquals("Vui lòng nhập đủ thông tin bắt buộc.", rejected(400));
    }

    @Test @DisplayName("UTCID11: Cấp độ không tồn tại ('N6') -> 400 'Cấp độ phải là N5, N4, N3, N2 hoặc N1.'")
    void utcid11_unknownLevel() {
        body.put("level", "N6");
        assertEquals("Cấp độ phải là N5, N4, N3, N2 hoặc N1.", rejected(400));
    }

    @Test @DisplayName("UTCID12: Đổi cấp độ khi đề đã có học viên làm -> 409 'Đề đã có học viên làm nên không đổi cấp độ được.'")
    void utcid12_changeLevelUsed() {
        used(12);
        body.put("level", "N2");
        assertEquals("Đề đã có học viên làm nên không đổi cấp độ được.", rejected(409));
    }

    @Test @DisplayName("UTCID13: Tháng thi sai dạng ('12/2024') -> 400 'Tháng thi ghi dạng YYYY-MM.'")
    void utcid13_badMonth() {
        body.put("examMonth", "12/2024");
        assertEquals("Tháng thi ghi dạng YYYY-MM.", rejected(400));
    }

    @Test @DisplayName("UTCID14: Người khác vừa sửa đề (phiên bản cũ) -> 409, không ghi đè")
    void utcid14_staleVersion() {
        body.put("version", VERSION - 1);
        assertEquals(CONFLICT, rejected(409));
    }

    @Test @DisplayName("UTCID15: Đề không tồn tại -> 404")
    void utcid15_missingExam() {
        noExam();
        assertEquals(MISSING, rejected(404));
    }
}
