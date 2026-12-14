package com.kizuna.features.practice.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.*;

/** Bảng practice_files: chỉ giữ khóa file trong kho lưu trữ, không giữ nội dung file. */
@Repository
@RequiredArgsConstructor
public class PracticeFileRepository {
    private static final String INSERT = "INSERT INTO practice_files(file_id,exam_id,kind,storage_key,original_name,content_type,size_bytes,created_by) VALUES (?,?,?,?,?,?,?,?)";
    private static final int[] INSERT_TYPES = {Types.OTHER, Types.OTHER, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.BIGINT, Types.OTHER};

    private final JdbcTemplate jdbc;

    /** Tham số theo thứ tự cột: file_id, exam_id, kind, storage_key, original_name, content_type, size_bytes, created_by. */
    public void insert(Object[] row) { jdbc.update(INSERT, row); }

    /** Khai báo kiểu cột để ô trống (null) không khiến driver phải hỏi DB kiểu của từng tham số. */
    public void insertAll(List<Object[]> rows) {
        if (!rows.isEmpty()) jdbc.batchUpdate(INSERT, rows, INSERT_TYPES);
    }

    public Optional<Map<String, Object>> findById(UUID fileId) {
        return jdbc.queryForList("SELECT storage_key,content_type FROM practice_files WHERE file_id=?", fileId).stream().findFirst();
    }

    public Optional<Map<String, Object>> findInfo(UUID fileId) {
        return jdbc.queryForList("SELECT original_name,size_bytes,content_type FROM practice_files WHERE file_id=?", fileId).stream().findFirst();
    }

    public boolean exists(UUID fileId) {
        return !jdbc.queryForList("SELECT 1 FROM practice_files WHERE file_id=?", fileId).isEmpty();
    }

    public String storageKey(UUID fileId) {
        return jdbc.queryForObject("SELECT storage_key FROM practice_files WHERE file_id=?", String.class, fileId);
    }

    public List<String> imageKeys(UUID examId) {
        return jdbc.queryForList("SELECT storage_key FROM practice_files WHERE exam_id=? AND kind='IMAGE'", String.class, examId);
    }

    public List<String> allKeys(UUID examId) {
        return jdbc.queryForList("SELECT storage_key FROM practice_files WHERE exam_id=?", String.class, examId);
    }

    public void deleteImages(UUID examId) { jdbc.update("DELETE FROM practice_files WHERE exam_id=? AND kind='IMAGE'", examId); }

    public void deleteByExam(UUID examId) { jdbc.update("DELETE FROM practice_files WHERE exam_id=?", examId); }

    public void delete(UUID fileId) { jdbc.update("DELETE FROM practice_files WHERE file_id=?", fileId); }

    /** Chỉ xóa khi không còn câu hỏi hay đoạn đọc nào dùng ảnh. */
    public void deleteIfUnused(UUID fileId) {
        jdbc.update("DELETE FROM practice_files WHERE file_id=? AND NOT EXISTS (SELECT 1 FROM practice_questions WHERE image_file_id=?) AND NOT EXISTS (SELECT 1 FROM practice_groups WHERE image_file_id=?)",
                fileId, fileId, fileId);
    }
}
