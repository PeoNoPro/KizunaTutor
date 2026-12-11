package com.kizuna.features.practice.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.*;

/** Lượt luyện đề của học viên: bảng practice_attempts và practice_attempt_answers. */
@Repository
@RequiredArgsConstructor
public class PracticeAttemptRepository {
    /** Câu có lần trả lời gần nhất (trong các bài đã nộp) bị sai. Tham số: mã học viên. */
    private static final String WRONG = """
        SELECT x.question_id FROM (SELECT a.question_id,a.is_correct,row_number() OVER (PARTITION BY a.question_id ORDER BY t.submitted_at DESC) AS rn
          FROM practice_attempt_answers a JOIN practice_attempts t ON t.attempt_id=a.attempt_id
          WHERE t.learner_id=? AND t.submitted_at IS NOT NULL AND a.chosen IS NOT NULL) x WHERE x.rn=1 AND x.is_correct=false""";

    private final JdbcTemplate jdbc;

    /** Thông tin một lượt làm mới. */
    public record NewAttempt(UUID attemptId, UUID learner, String level, String mode, UUID examId, String sections,
                             boolean wrongOnly, int questionCount, OffsetDateTime deadline) { }

    /** Mã câu của đề thuộc các phần đã chọn, theo thứ tự trong đề; {@code wrongOnlyLearner} khác null thì chỉ lấy câu học viên đó làm sai. */
    public List<UUID> findQuestionIds(UUID examId, List<String> sections, UUID wrongOnlyLearner) {
        var in = String.join(",", Collections.nCopies(sections.size(), "?"));
        var args = new ArrayList<Object>(); args.add(examId); args.addAll(sections);
        String wrong = wrongOnlyLearner != null ? " AND q.question_id IN (" + WRONG + ")" : "";
        if (wrongOnlyLearner != null) args.add(wrongOnlyLearner);
        return jdbc.queryForList("SELECT q.question_id FROM practice_questions q JOIN practice_mondai m ON m.mondai_id=q.mondai_id WHERE q.exam_id=? AND m.section IN (" + in + ")"
                + wrong + " ORDER BY m.sort_order,q.sort_order", UUID.class, args.toArray());
    }

    public void insert(NewAttempt a) {
        jdbc.update("INSERT INTO practice_attempts(attempt_id,learner_id,level,mode,exam_id,sections,wrong_only,question_count,deadline_at) VALUES (?,?,?,?,?,?,?,?,?)",
                a.attemptId(), a.learner(), a.level(), a.mode(), a.examId(), a.sections(), a.wrongOnly(), a.questionCount(), a.deadline());
    }

    public void insertAnswer(UUID attemptId, UUID questionId, int position) {
        jdbc.update("INSERT INTO practice_attempt_answers(attempt_id,question_id,position) VALUES (?,?,?)", attemptId, questionId, position);
    }

    /** {@code lock}: khóa dòng bài làm trong transaction đang mở. */
    public Optional<Map<String, Object>> findById(UUID attemptId, boolean lock) {
        return jdbc.queryForList("SELECT * FROM practice_attempts WHERE attempt_id=?" + (lock ? " FOR UPDATE" : ""), attemptId).stream().findFirst();
    }

    public List<Map<String, Object>> findAnswers(UUID attemptId) {
        return jdbc.queryForList("SELECT question_id,position,chosen,flagged,is_correct FROM practice_attempt_answers WHERE attempt_id=? ORDER BY position", attemptId);
    }

    /** Trả về số dòng đã sửa (0 nếu câu không thuộc bài làm). */
    public int updateAnswer(UUID attemptId, UUID questionId, Integer chosen, boolean flagged) {
        return jdbc.update("UPDATE practice_attempt_answers SET chosen=?,flagged=?,answered_at=CASE WHEN ? IS NULL THEN answered_at ELSE now() END WHERE attempt_id=? AND question_id=?",
                chosen, flagged, chosen, attemptId, questionId);
    }

    public void markCorrectness(UUID attemptId) {
        jdbc.update("""
            UPDATE practice_attempt_answers a SET is_correct=(a.chosen IS NOT NULL AND a.chosen=q.correct)
            FROM practice_questions q WHERE q.question_id=a.question_id AND a.attempt_id=?""", attemptId);
    }

    public void markSubmitted(UUID attemptId) {
        jdbc.update("""
            UPDATE practice_attempts SET submitted_at=now(),
                   correct_count=(SELECT count(*) FROM practice_attempt_answers WHERE attempt_id=? AND is_correct)
            WHERE attempt_id=? AND submitted_at IS NULL""", attemptId, attemptId);
    }

    public List<Map<String, Object>> sectionScores(UUID attemptId) {
        return jdbc.queryForList("""
            SELECT m.section,count(*) AS total,count(*) FILTER (WHERE a.is_correct) AS correct
            FROM practice_attempt_answers a JOIN practice_questions q ON q.question_id=a.question_id JOIN practice_mondai m ON m.mondai_id=q.mondai_id
            WHERE a.attempt_id=? GROUP BY m.section ORDER BY CASE m.section WHEN 'VOCAB' THEN 0 WHEN 'GRAMMAR_READING' THEN 1 ELSE 2 END""", attemptId);
    }

    /** Lịch sử làm bài, đã JOIN sẵn tên đề để tránh một truy vấn cho mỗi dòng. */
    public List<Map<String, Object>> findHistory(UUID learner, int limit, int offset) {
        return jdbc.queryForList("SELECT a.*,e.title AS exam_title,(e.status='PUBLISHED') AS exam_open FROM practice_attempts a LEFT JOIN practice_exams e ON e.exam_id=a.exam_id WHERE a.learner_id=? ORDER BY a.started_at DESC LIMIT ? OFFSET ?",
                learner, limit, offset);
    }

    public long countByLearner(UUID learner) {
        Long total = jdbc.queryForObject("SELECT count(*) FROM practice_attempts WHERE learner_id=?", Long.class, learner);
        return total == null ? 0 : total;
    }
}
