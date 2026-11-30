package com.kizuna.features.practice.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.*;

/** Nội dung đề: bảng practice_mondai, practice_groups và practice_questions. */
@Repository
@RequiredArgsConstructor
public class PracticeQuestionRepository {
    private static final String SELECT = """
        SELECT q.question_id,q.number,q.stem,q.options::text AS options,q.correct,q.explanation,q.script,q.image_file_id,
               q.sort_order,m.mondai_id,m.section,m.number AS mondai_number,m.instruction,m.sort_order AS mondai_order,
               g.group_id,g.passage,g.image_file_id AS group_image,e.exam_id,e.title AS exam_title,e.audio_file_id
        FROM practice_questions q JOIN practice_mondai m ON m.mondai_id=q.mondai_id JOIN practice_exams e ON e.exam_id=q.exam_id
        LEFT JOIN practice_groups g ON g.group_id=q.group_id""";

    private final JdbcTemplate jdbc;

    // ------------------------------------------------------------------ đọc

    /** Toàn bộ câu của một đề theo thứ tự trong đề, kèm mondai và đoạn đọc. */
    public List<Map<String, Object>> findByExam(UUID examId) {
        return jdbc.queryForList(SELECT + " WHERE q.exam_id=? ORDER BY m.sort_order,q.sort_order", examId);
    }

    /** Các câu theo mã; thứ tự kết quả do nơi gọi sắp lại. */
    public List<Map<String, Object>> findByIds(List<UUID> ids) {
        return jdbc.queryForList(SELECT + " WHERE q.question_id IN (" + String.join(",", Collections.nCopies(ids.size(), "?")) + ")", ids.toArray());
    }

    public long countByExam(UUID examId) { return count("SELECT count(*) FROM practice_questions WHERE exam_id=?", examId); }

    public long countListening(UUID examId) {
        return count("SELECT count(*) FROM practice_questions q JOIN practice_mondai m ON m.mondai_id=q.mondai_id WHERE q.exam_id=? AND m.section='LISTENING'", examId);
    }

    public Optional<Map<String, Object>> findForUpdate(UUID examId, UUID questionId) {
        return jdbc.queryForList("SELECT question_id,correct,stem,script,options::text AS options,"
                        + "(SELECT m.section FROM practice_mondai m WHERE m.mondai_id=q.mondai_id) AS section "
                        + "FROM practice_questions q WHERE question_id=? AND exam_id=? FOR UPDATE", questionId, examId)
                .stream().findFirst();
    }

    public Optional<Map<String, Object>> findImagesForUpdate(UUID examId, UUID questionId) {
        return jdbc.queryForList("SELECT group_id,image_file_id FROM practice_questions WHERE question_id=? AND exam_id=? FOR UPDATE", questionId, examId)
                .stream().findFirst();
    }

    public UUID groupImage(UUID groupId) {
        return jdbc.queryForObject("SELECT image_file_id FROM practice_groups WHERE group_id=?", UUID.class, groupId);
    }

    private long count(String sql, UUID examId) {
        Long n = jdbc.queryForObject(sql, Long.class, examId);
        return n == null ? 0 : n;
    }

    // ------------------------------------------------------------------ ghi

    public void updateQuestion(UUID questionId, String stem, String optionsJson, int correct, String explanation, String script) {
        jdbc.update("UPDATE practice_questions SET stem=?,options=CAST(? AS jsonb),correct=?,explanation=?,script=? WHERE question_id=?",
                stem, optionsJson, correct, explanation, script, questionId);
    }

    public void setQuestionImage(UUID questionId, UUID fileId) { jdbc.update("UPDATE practice_questions SET image_file_id=? WHERE question_id=?", fileId, questionId); }

    public void setGroupImage(UUID groupId, UUID fileId) { jdbc.update("UPDATE practice_groups SET image_file_id=? WHERE group_id=?", fileId, groupId); }

    /** Cột: mondai_id, exam_id, section, number, instruction, sort_order. */
    public void insertMondai(List<Object[]> rows) {
        insertAll("INSERT INTO practice_mondai(mondai_id,exam_id,section,number,instruction,sort_order) VALUES (?,?,?,?,?,?)",
                rows, new int[]{Types.OTHER, Types.OTHER, Types.VARCHAR, Types.INTEGER, Types.VARCHAR, Types.INTEGER});
    }

    /** Cột: group_id, mondai_id, code, passage, image_file_id, sort_order. */
    public void insertGroups(List<Object[]> rows) {
        insertAll("INSERT INTO practice_groups(group_id,mondai_id,code,passage,image_file_id,sort_order) VALUES (?,?,?,?,?,?)",
                rows, new int[]{Types.OTHER, Types.OTHER, Types.VARCHAR, Types.VARCHAR, Types.OTHER, Types.INTEGER});
    }

    /** Cột: question_id, exam_id, mondai_id, group_id, number, stem, options, correct, explanation, script, image_file_id, sort_order. */
    public void insertQuestions(List<Object[]> rows) {
        insertAll("""
                INSERT INTO practice_questions(question_id,exam_id,mondai_id,group_id,number,stem,options,correct,explanation,script,image_file_id,sort_order)
                VALUES (?,?,?,?,?,?,CAST(? AS jsonb),?,?,?,?,?)""",
                rows, new int[]{Types.OTHER, Types.OTHER, Types.OTHER, Types.OTHER, Types.INTEGER, Types.VARCHAR, Types.VARCHAR, Types.INTEGER,
                        Types.VARCHAR, Types.VARCHAR, Types.OTHER, Types.INTEGER});
    }

    /** Xóa toàn bộ câu hỏi, đoạn đọc và mondai của đề (đúng thứ tự khóa ngoại). */
    public void deleteByExam(UUID examId) {
        jdbc.update("DELETE FROM practice_questions WHERE exam_id=?", examId);
        jdbc.update("DELETE FROM practice_groups WHERE mondai_id IN (SELECT mondai_id FROM practice_mondai WHERE exam_id=?)", examId);
        jdbc.update("DELETE FROM practice_mondai WHERE exam_id=?", examId);
    }

    private void insertAll(String sql, List<Object[]> rows, int[] types) {
        if (!rows.isEmpty()) jdbc.batchUpdate(sql, rows, types);
    }
}
