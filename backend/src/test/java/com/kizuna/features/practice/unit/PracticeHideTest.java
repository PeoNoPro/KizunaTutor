package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test quản lý đề luyện thi: Ẩn đề - PracticeAdminService.hide(examId). (spec 013 FR-005)
 * Ẩn không xóa dữ liệu; đề đã có người làm chỉ được ẩn, không xóa. Theo ghi chú 2026-11-22 của spec, API cho phép ẩn cả đề Nháp
 * và không kiểm phiên bản (lệnh sau cùng thắng).
 */
class PracticeHideTest extends PracticeAdminTestBase {

    private void hidden() { verify(jdbc).update(startsWith("UPDATE practice_exams SET status='HIDDEN'"), eq(EXAM)); }

    @Test @DisplayName("UTCID01: Ẩn đề Đã đăng -> chuyển Đã ẩn, không xóa câu hỏi hay tệp")
    void utcid01_hidePublished() {
        exam("PUBLISHED", OffsetDateTime.parse("2026-11-01T08:00:00Z"));
        assertEquals(DETAIL, service.hide(EXAM));
        hidden();
        assertTrue(updates.stream().noneMatch(u -> u[0].toString().startsWith("DELETE")));
        verifyNoInteractions(storage);
    }

    @Test @DisplayName("UTCID02: Ẩn đề đã có học viên làm -> ẩn được (đề có người làm chỉ ẩn, không xóa)")
    void utcid02_hideUsedExam() {
        exam("PUBLISHED", OffsetDateTime.parse("2026-11-01T08:00:00Z"));
        used(120);
        service.hide(EXAM);
        hidden();
    }

    @Test @DisplayName("UTCID03: Ẩn đề Nháp chưa đăng -> API vẫn chuyển sang Đã ẩn (giao diện chỉ hiện nút với đề đã đăng)")
    void utcid03_hideDraft() {
        exam("DRAFT", null);
        service.hide(EXAM);
        hidden();
    }

    @Test @DisplayName("UTCID04: Đề không tồn tại -> 404")
    void utcid04_missingExam() {
        noExam();
        assertEquals(MISSING, fails(404, () -> service.hide(EXAM)).getMessage());
        nothingWritten();
    }
}
