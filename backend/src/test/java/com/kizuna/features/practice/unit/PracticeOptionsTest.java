package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test luyện đề JLPT: Hộp chọn đề - PracticeLearnerService.options(). (spec 013 FR-011)
 * Chỉ liệt kê đề Đã đăng, nhóm theo cấp độ N5 → N1, kèm tháng thi, số câu và số phút từng phần.
 */
class PracticeOptionsTest extends PracticeLearnerTestBase {

    private static Map<String, Object> exam(String level, String title) {
        var r = new HashMap<String, Object>();
        r.put("exam_id", UUID.randomUUID()); r.put("title", title); r.put("level", level); r.put("exam_month", LocalDate.of(2024, 12, 1));
        r.put("vocab", 35L); r.put("grammar", 32L); r.put("listening", 28L);
        r.put("minutes_vocab", 30); r.put("minutes_grammar", 70); r.put("minutes_listening", 40);
        return r;
    }

    private void published(List<Map<String, Object>> rows) {
        when(jdbc.queryForList(contains("WHERE e.status='PUBLISHED'"))).thenReturn(rows);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> levels(Map<String, Object> options) { return (List<Map<String, Object>>) options.get("levels"); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> exams(Map<String, Object> level) { return (List<Map<String, Object>>) level.get("exams"); }

    @Test @DisplayName("UTCID01: Có đề N3 và N5 đã đăng -> nhóm đúng cấp độ, kèm tháng thi, số câu và số phút từng phần")
    void utcid01_groupedByLevel() {
        published(List.of(exam("N3", "Đề N3 tháng 12/2024"), exam("N5", "Đề N5 tháng 7/2024")));

        var options = service.options();

        var n3 = exams(levels(options).get(2)).get(0);
        assertEquals("Đề N3 tháng 12/2024", n3.get("title"));
        assertEquals("2024-12", n3.get("examMonth"));
        assertEquals(Map.of("VOCAB", 35L, "GRAMMAR_READING", 32L, "LISTENING", 28L), n3.get("counts"));
        assertEquals(Map.of("VOCAB", 30, "GRAMMAR_READING", 70, "LISTENING", 40), n3.get("minutes"));
        assertEquals(1, exams(levels(options).get(0)).size());
    }

    @Test @DisplayName("UTCID02: Chưa có đề nào được đăng -> vẫn đủ 5 cấp độ theo thứ tự N5 → N1, mỗi cấp danh sách rỗng")
    void utcid02_noPublishedExam() {
        published(List.of());
        var options = service.options();
        assertEquals(List.of("N5", "N4", "N3", "N2", "N1"), levels(options).stream().map(l -> l.get("level")).toList());
        levels(options).forEach(l -> assertTrue(exams(l).isEmpty()));
    }

    @Test @DisplayName("UTCID03: Chỉ lấy đề Đã đăng (câu truy vấn lọc status='PUBLISHED'); kèm nhãn các phần thi")
    void utcid03_onlyPublished() {
        published(List.of());
        var options = service.options();
        verify(jdbc).queryForList(contains("WHERE e.status='PUBLISHED'"));
        assertEquals("Nghe", ((Map<?, ?>) options.get("sectionLabels")).get("LISTENING"));
    }

    @Test @DisplayName("UTCID04: Dữ liệu có đề cấp độ không hợp lệ ('N6') -> bỏ qua, không hiện trong hộp chọn")
    void utcid04_unknownLevelIgnored() {
        published(List.of(exam("N6", "Đề lỗi")));
        levels(service.options()).forEach(l -> assertTrue(exams(l).isEmpty()));
    }
}
