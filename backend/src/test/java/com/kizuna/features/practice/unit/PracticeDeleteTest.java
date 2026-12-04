package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test quản lý đề luyện thi: Xóa đề - PracticeAdminService.delete(examId).
 * Xóa được đề ở mọi trạng thái (Nháp / Đã đăng / Đã ẩn) nếu chưa có học viên làm; xóa cả câu hỏi, đoạn đọc, mondai, tệp đính kèm.
 * Đề đã có học viên làm thì chỉ được Ẩn (giữ lịch sử và điểm).
 */
class PracticeDeleteTest extends PracticeAdminTestBase {
    private static final String USED = "Đề đã có học viên làm nên không xóa được (để giữ lịch sử và điểm của học viên). Hãy Ẩn đề.";

    @Test @DisplayName("UTCID01: Đề Nháp chưa từng đăng, chưa ai làm -> xóa đề và mọi dữ liệu kèm theo, xóa tệp trên nơi lưu")
    void utcid01_deleteDraft() {
        exam("DRAFT", null);
        when(jdbc.queryForList(startsWith("SELECT storage_key FROM practice_files"), eq(String.class), eq(EXAM)))
                .thenReturn(List.of("exam/e1/nghe.mp3", "exam/e1/anh.png"));

        service.delete(EXAM);

        verify(jdbc).update(startsWith("DELETE FROM practice_questions"), eq(EXAM));
        verify(jdbc).update(startsWith("DELETE FROM practice_mondai"), eq(EXAM));
        verify(jdbc).update(startsWith("DELETE FROM practice_files"), eq(EXAM));
        verify(jdbc).update(startsWith("DELETE FROM practice_exams"), eq(EXAM));
        verify(storage).delete("exam/e1/nghe.mp3");
        verify(storage).delete("exam/e1/anh.png");
    }

    @Test @DisplayName("UTCID02: Đề Nháp chưa có tệp đính kèm -> xóa được, không gọi nơi lưu tệp")
    void utcid02_deleteDraftWithoutFiles() {
        exam("DRAFT", null);
        when(jdbc.queryForList(startsWith("SELECT storage_key FROM practice_files"), eq(String.class), eq(EXAM))).thenReturn(List.of());
        service.delete(EXAM);
        verify(jdbc).update(startsWith("DELETE FROM practice_exams"), eq(EXAM));
        verifyNoInteractions(storage);
    }

    @Test @DisplayName("UTCID03: Đề đang Đã đăng nhưng chưa ai làm -> xóa được")
    void utcid03_publishedUnused() {
        exam("PUBLISHED", OffsetDateTime.parse("2026-11-01T08:00:00Z"));
        when(jdbc.queryForList(startsWith("SELECT storage_key FROM practice_files"), eq(String.class), eq(EXAM))).thenReturn(List.of());
        service.delete(EXAM);
        verify(jdbc).update(startsWith("DELETE FROM practice_exams"), eq(EXAM));
    }

    @Test @DisplayName("UTCID04: Đề Đã ẩn (từng đăng) nhưng chưa ai làm -> xóa được")
    void utcid04_hiddenUnused() {
        exam("HIDDEN", OffsetDateTime.parse("2026-11-01T08:00:00Z"));
        when(jdbc.queryForList(startsWith("SELECT storage_key FROM practice_files"), eq(String.class), eq(EXAM))).thenReturn(List.of());
        service.delete(EXAM);
        verify(jdbc).update(startsWith("DELETE FROM practice_exams"), eq(EXAM));
    }

    @Test @DisplayName("UTCID05: Đề Đã đăng và đã có học viên làm -> 409 'Đề đã có học viên làm nên không xóa được...'")
    void utcid05_publishedUsed() {
        exam("PUBLISHED", OffsetDateTime.parse("2026-11-01T08:00:00Z"));
        used(3);
        assertEquals(USED, fails(409, () -> service.delete(EXAM)).getMessage());
        nothingWritten();
    }

    @Test @DisplayName("UTCID06: Đề Nháp nhưng đã có học viên làm -> 409")
    void utcid06_draftWithAttempts() {
        exam("DRAFT", null);
        used(12);
        assertEquals(USED, fails(409, () -> service.delete(EXAM)).getMessage());
        nothingWritten();
    }

    @Test @DisplayName("UTCID07: Đề không tồn tại -> 404")
    void utcid07_missingExam() {
        noExam();
        assertEquals(MISSING, fails(404, () -> service.delete(EXAM)).getMessage());
        nothingWritten();
    }
}
