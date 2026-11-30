package com.kizuna.features.practice.service;

import com.kizuna.features.practice.dto.PracticeImportProblem;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** FE-13: Ngân hàng đề của cán bộ học vụ — tạo đề từ Excel, xem/sửa câu, tải file nghe, đăng/ẩn/xóa. */
public interface PracticeAdminService {

    List<Map<String, Object>> list(String level, String status);

    Map<String, Object> detail(UUID examId);

    Map<String, Object> create(UUID actor, MultipartFile excel);

    /** Nhập lại nội dung cho đề còn Nháp và chưa có ai làm: thay toàn bộ câu hỏi và ảnh (giữ file nghe). */
    Map<String, Object> reimport(UUID actor, UUID examId, MultipartFile excel);

    Map<String, Object> updateInfo(UUID examId, Map<String, Object> body);

    Map<String, Object> updateQuestion(UUID examId, UUID questionId, Map<String, Object> body);

    /** Đổi ảnh ({@code file == null} là bỏ ảnh) của câu hoặc đoạn đọc chứa câu ({@code target = question | group}). */
    Map<String, Object> setImage(UUID actor, UUID examId, UUID questionId, String target, MultipartFile file);

    Map<String, Object> uploadAudio(UUID actor, UUID examId, String contentType, String fileName, InputStream body);

    Map<String, Object> publish(UUID examId);

    Map<String, Object> hide(UUID examId);

    /** Xóa được đề ở mọi trạng thái nếu chưa có học viên nào làm; đã có người làm thì chỉ được Ẩn. */
    void delete(UUID examId);

    /** Lỗi tệp đề theo từng dòng: controller trả danh sách để trang hiện cho học vụ sửa. */
    final class InvalidExam extends RuntimeException {
        public final List<PracticeImportProblem> problems;

        public InvalidExam(List<PracticeImportProblem> problems) {
            super("Tệp đề còn lỗi.");
            this.problems = problems;
        }
    }
}
