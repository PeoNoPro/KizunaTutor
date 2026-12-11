package com.kizuna.features.practice.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.*;

/** Bảng practice_exams. */
@Repository
@RequiredArgsConstructor
public class PracticeExamRepository {
    private final JdbcTemplate jdbc;

    /** Thông tin chung của đề mà học vụ nhập hoặc sửa được. */
    public record Info(String title, String level, LocalDate examMonth, String source, int minutesVocab, int minutesGrammar, int minutesListening) { }

    // ------------------------------------------------------------------ đọc

    /** Danh sách đề cho học vụ, kèm số câu và số câu trả lời đã có; {@code level}, {@code status} null là không lọc. */
    public List<Map<String, Object>> findAll(String level, String status) {
        var sql = new StringBuilder("""
            SELECT e.exam_id,e.title,e.level,e.exam_month,e.status,e.updated_at,e.published_at,e.audio_file_id IS NOT NULL AS has_audio,
                   (SELECT count(*) FROM practice_questions q WHERE q.exam_id=e.exam_id) AS questions,
                   (SELECT count(*) FROM practice_questions q JOIN practice_mondai m ON m.mondai_id=q.mondai_id WHERE q.exam_id=e.exam_id AND m.section='LISTENING') AS listening,
                   (SELECT count(*) FROM practice_attempt_answers a JOIN practice_questions q ON q.question_id=a.question_id WHERE q.exam_id=e.exam_id) AS answers
            FROM practice_exams e WHERE true""");
        var args = new ArrayList<Object>();
        if (level != null) { sql.append(" AND e.level=?"); args.add(level); }
        if (status != null) { sql.append(" AND e.status=?"); args.add(status); }
        sql.append(" ORDER BY e.updated_at DESC, e.title");   // đề sửa gần đây nhất lên đầu
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** Đề đã đăng kèm số câu từng phần (hộp chọn của học viên). */
    public List<Map<String, Object>> findPublishedOptions() {
        return jdbc.queryForList("""
            SELECT e.exam_id,e.title,e.level,e.exam_month,e.minutes_vocab,e.minutes_grammar,e.minutes_listening,
                   count(*) FILTER (WHERE m.section='VOCAB') AS vocab,count(*) FILTER (WHERE m.section='GRAMMAR_READING') AS grammar,
                   count(*) FILTER (WHERE m.section='LISTENING') AS listening
            FROM practice_exams e JOIN practice_questions q ON q.exam_id=e.exam_id JOIN practice_mondai m ON m.mondai_id=q.mondai_id
            WHERE e.status='PUBLISHED' GROUP BY e.exam_id ORDER BY e.level DESC,e.exam_month DESC NULLS LAST,e.title""");
    }

    /** {@code lock}: khóa dòng đề trong transaction đang mở. */
    public Optional<Map<String, Object>> findById(UUID examId, boolean lock) {
        return jdbc.queryForList("SELECT * FROM practice_exams WHERE exam_id=?" + (lock ? " FOR UPDATE" : ""), examId).stream().findFirst();
    }

    /**
     * Đề đang mở cho học viên. Khóa chia sẻ ({@code FOR SHARE}) đến hết transaction bắt đầu bài: học vụ xóa đề cùng lúc
     * thì phải đợi, rồi thấy đề đã có người làm nên không xóa được (hoặc học viên thấy đề không còn).
     */
    public Optional<Map<String, Object>> findPublished(UUID examId, String level) {
        return jdbc.queryForList("SELECT * FROM practice_exams WHERE exam_id=? AND status='PUBLISHED' AND level=? FOR SHARE", examId, level).stream().findFirst();
    }

    public Optional<Map<String, Object>> findTitleAndMinutes(Object examId) {
        return jdbc.queryForList("SELECT title,minutes_vocab,minutes_grammar,minutes_listening FROM practice_exams WHERE exam_id=?", examId).stream().findFirst();
    }

    /** Đề còn mở cho học viên (đang PUBLISHED); đề đã ẩn hoặc đã xóa thì false. */
    public boolean isPublished(Object examId) {
        Boolean open = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM practice_exams WHERE exam_id=? AND status='PUBLISHED')", Boolean.class, examId);
        return Boolean.TRUE.equals(open);
    }

    public String findTitle(Object examId) {
        return jdbc.queryForList("SELECT title FROM practice_exams WHERE exam_id=?", String.class, examId).stream().findFirst().orElse(null);
    }

    public Object audioFileId(UUID examId) {
        return jdbc.queryForObject("SELECT audio_file_id FROM practice_exams WHERE exam_id=?", Object.class, examId);
    }

    /** Số câu trả lời học viên đã có trên đề; khác 0 nghĩa là đề đã có người làm. */
    public long countAnswers(UUID examId) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM practice_attempt_answers a JOIN practice_questions q ON q.question_id=a.question_id WHERE q.exam_id=?", Long.class, examId);
        return n == null ? 0 : n;
    }

    /** Khóa theo tên đề đến hết transaction để hai người tạo cùng tên một lúc không lọt. */
    public void lockTitle(String title) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext('practice-title:' || lower(regexp_replace(btrim(?), '\\s+', ' ', 'g'))))::text",
                String.class, title);
    }

    /** So tên không phân biệt hoa/thường, bỏ khoảng trắng thừa; {@code exceptExamId} là đề đang sửa. */
    public boolean titleExists(String title, UUID exceptExamId) {
        Boolean taken = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM practice_exams
                               WHERE lower(regexp_replace(btrim(title), '\\s+', ' ', 'g')) = lower(regexp_replace(btrim(?), '\\s+', ' ', 'g'))
                                 AND (?::uuid IS NULL OR exam_id <> ?::uuid))""", Boolean.class, title, exceptExamId, exceptExamId);
        return Boolean.TRUE.equals(taken);
    }

    // ------------------------------------------------------------------ ghi

    public void insertDraft(UUID examId, Info info, UUID actor) {
        jdbc.update("""
            INSERT INTO practice_exams(exam_id,title,level,exam_month,source,minutes_vocab,minutes_grammar,minutes_listening,status,created_by)
            VALUES (?,?,?,?,?,?,?,?,'DRAFT',?)""", examId, info.title(), info.level(), info.examMonth(), info.source(),
                info.minutesVocab(), info.minutesGrammar(), info.minutesListening(), actor);
    }

    public void updateInfo(UUID examId, Info info) {
        jdbc.update("UPDATE practice_exams SET title=?,level=?,exam_month=?,source=?,minutes_vocab=?,minutes_grammar=?,minutes_listening=?,updated_at=now(),version=version+1 WHERE exam_id=?",
                info.title(), info.level(), info.examMonth(), info.source(), info.minutesVocab(), info.minutesGrammar(), info.minutesListening(), examId);
    }

    public void setAudio(UUID examId, UUID fileId) {
        jdbc.update("UPDATE practice_exams SET audio_file_id=?,updated_at=now(),version=version+1 WHERE exam_id=?", fileId, examId);
    }

    public void clearAudio(UUID examId) { jdbc.update("UPDATE practice_exams SET audio_file_id=NULL WHERE exam_id=?", examId); }

    public void publish(UUID examId) {
        jdbc.update("UPDATE practice_exams SET status='PUBLISHED',published_at=coalesce(published_at,now()),updated_at=now(),version=version+1 WHERE exam_id=?", examId);
    }

    public void hide(UUID examId) {
        jdbc.update("UPDATE practice_exams SET status='HIDDEN',updated_at=now(),version=version+1 WHERE exam_id=?", examId);
    }

    /** Tăng phiên bản đề sau khi sửa nội dung. */
    public void touch(UUID examId) { jdbc.update("UPDATE practice_exams SET updated_at=now(),version=version+1 WHERE exam_id=?", examId); }

    public void delete(UUID examId) { jdbc.update("DELETE FROM practice_exams WHERE exam_id=?", examId); }
}
