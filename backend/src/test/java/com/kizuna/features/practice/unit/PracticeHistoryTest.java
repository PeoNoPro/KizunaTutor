package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test luyện đề JLPT: Lịch sử làm bài - PracticeLearnerService.history(learner, page, size).
 * Chỉ bài của chính học viên, mới nhất trước; trang từ 0, mỗi trang 1–50.
 */
class PracticeHistoryTest extends PracticeLearnerTestBase {

    private void rows(List<Map<String, Object>> rows, Long total) {
        when(jdbc.queryForList(startsWith("SELECT a.*,e.title AS exam_title"), eq(LEARNER), anyInt(), anyInt())).thenReturn(rows);
        when(jdbc.queryForObject(startsWith("SELECT count(*) FROM practice_attempts"), eq(Long.class), eq(LEARNER))).thenReturn(total);
    }

    private static Map<String, Object> submitted() {
        var a = new HashMap<String, Object>();
        a.put("attempt_id", ATTEMPT); a.put("level", "N3"); a.put("mode", "EXAM"); a.put("wrong_only", false);
        a.put("sections", "VOCAB,LISTENING"); a.put("exam_id", EXAM); a.put("exam_title", "Đề N3 tháng 12/2024");
        a.put("question_count", 50); a.put("correct_count", 38);
        a.put("started_at", OffsetDateTime.parse("2026-11-20T08:00:00Z")); a.put("submitted_at", OffsetDateTime.parse("2026-11-20T09:30:00Z"));
        return a;
    }

    private void noQuery() { verify(jdbc, never()).queryForList(startsWith("SELECT a.*"), any(Object[].class)); }

    @Test @DisplayName("UTCID01: Học viên có bài đã nộp -> trả tên đề, phần thi, số câu đúng / tổng, tổng số bài")
    void utcid01_history() {
        rows(List.of(submitted()), 11L);

        var result = service.history(LEARNER, 0, 10);

        @SuppressWarnings("unchecked") var item = ((List<Map<String, Object>>) result.get("items")).get(0);
        assertEquals("Đề N3 tháng 12/2024", item.get("examTitle"));
        assertEquals(List.of("Từ vựng", "Nghe"), item.get("sectionLabels"));
        assertEquals(38, item.get("correctCount"));
        assertEquals(50, item.get("questionCount"));
        assertEquals(true, item.get("submitted"));
        assertEquals(11L, result.get("totalElements"));
        verify(jdbc).queryForList(startsWith("SELECT a.*,e.title AS exam_title"), eq(LEARNER), eq(10), eq(0));
    }

    @Test @DisplayName("UTCID02: Chưa làm bài nào -> danh sách rỗng, tổng 0")
    void utcid02_empty() {
        rows(List.of(), null);
        var result = service.history(LEARNER, 0, 10);
        assertEquals(List.of(), result.get("items"));
        assertEquals(0L, result.get("totalElements"));
    }

    @Test @DisplayName("UTCID03: Trang 2, cỡ 10 -> bỏ qua 20 bài đầu")
    void utcid03_secondPage() {
        rows(List.of(), 25L);
        service.history(LEARNER, 2, 10);
        verify(jdbc).queryForList(startsWith("SELECT a.*,e.title AS exam_title"), eq(LEARNER), eq(10), eq(20));
    }

    @Test @DisplayName("UTCID04: Cỡ trang 1 (biên dưới) -> hợp lệ")
    void utcid04_size1() {
        rows(List.of(), 0L);
        assertEquals(1, service.history(LEARNER, 0, 1).get("size"));
    }

    @Test @DisplayName("UTCID05: Cỡ trang 50 (biên trên) -> hợp lệ")
    void utcid05_size50() {
        rows(List.of(), 0L);
        assertEquals(50, service.history(LEARNER, 0, 50).get("size"));
    }

    @Test @DisplayName("UTCID06: Cỡ trang 51 (vượt biên) -> 400")
    void utcid06_size51() {
        assertEquals(INVALID, fails(400, () -> service.history(LEARNER, 0, 51)).getMessage());
        noQuery();
    }

    @Test @DisplayName("UTCID07: Cỡ trang 0 (dưới biên) -> 400")
    void utcid07_size0() {
        fails(400, () -> service.history(LEARNER, 0, 0));
        noQuery();
    }

    @Test @DisplayName("UTCID08: Số trang âm -> 400")
    void utcid08_negativePage() {
        fails(400, () -> service.history(LEARNER, -1, 10));
        noQuery();
    }
}
