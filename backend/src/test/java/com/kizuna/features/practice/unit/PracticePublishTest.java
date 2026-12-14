package com.kizuna.features.practice.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test quản lý đề luyện thi: Đăng đề - PracticeAdminService.publish(examId).
 * Đề phải có ít nhất một câu hỏi; có phần Nghe thì phải có file nghe. Đăng xong học viên mới thấy đề.
 */
class PracticePublishTest extends PracticeAdminTestBase {

    /** Đề có questions câu, trong đó listening câu phần Nghe; hasAudio: đã tải file nghe. */
    private void content(long questions, long listening, boolean hasAudio) {
        when(jdbc.queryForObject(startsWith("SELECT count(*) FROM practice_questions WHERE"), eq(Long.class), eq(EXAM))).thenReturn(questions);
        when(jdbc.queryForObject(startsWith("SELECT count(*) FROM practice_questions q JOIN"), eq(Long.class), eq(EXAM))).thenReturn(listening);
        when(jdbc.queryForObject(startsWith("SELECT audio_file_id"), eq(Object.class), eq(EXAM))).thenReturn(hasAudio ? UUID.randomUUID() : null);
    }

    private void published() { verify(jdbc).update(startsWith("UPDATE practice_exams SET status='PUBLISHED'"), eq(EXAM)); }

    @Test @DisplayName("UTCID01: Draft exam with 103 questions, Listening section and audio uploaded -> Published")
    void utcid01_publishWithListening() {
        exam("DRAFT", null);
        content(103, 28, true);
        assertEquals(DETAIL, service.publish(EXAM));
        published();
    }

    @Test @DisplayName("UTCID02: Exam without Listening section and no audio -> still published")
    void utcid02_publishWithoutListening() {
        exam("DRAFT", null);
        content(75, 0, false);
        service.publish(EXAM);
        published();
    }

    @Test @DisplayName("UTCID03: Republish a hidden exam -> Published, first publish date kept")
    void utcid03_republishHidden() {
        exam("HIDDEN", OffsetDateTime.parse("2026-11-01T08:00:00Z"));
        content(75, 0, false);
        service.publish(EXAM);
        verify(jdbc).update(contains("published_at=coalesce(published_at,now())"), eq(EXAM));
    }

    @Test @DisplayName("UTCID04: Exam with exactly 1 question (lower boundary) -> published")
    void utcid04_singleQuestion() {
        exam("DRAFT", null);
        content(1, 0, false);
        service.publish(EXAM);
        published();
    }

    @Test @DisplayName("UTCID05: Exam has no questions (0) -> 409 'Đề chưa có câu hỏi nào.'")
    void utcid05_noQuestions() {
        exam("DRAFT", null);
        content(0, 0, false);
        assertEquals("Đề chưa có câu hỏi nào.", fails(409, () -> service.publish(EXAM)).getMessage());
        nothingWritten();
    }

    @Test @DisplayName("UTCID06: Exam has a Listening section but no audio -> 409 'Đề có phần Nghe nhưng chưa tải file nghe.'")
    void utcid06_listeningWithoutAudio() {
        exam("DRAFT", null);
        content(103, 28, false);
        assertEquals("Đề có phần Nghe nhưng chưa tải file nghe.", fails(409, () -> service.publish(EXAM)).getMessage());
        nothingWritten();
    }

    @Test @DisplayName("UTCID07: Exam does not exist -> 404")
    void utcid07_missingExam() {
        noExam();
        assertEquals(MISSING, fails(404, () -> service.publish(EXAM)).getMessage());
        nothingWritten();
    }
}
