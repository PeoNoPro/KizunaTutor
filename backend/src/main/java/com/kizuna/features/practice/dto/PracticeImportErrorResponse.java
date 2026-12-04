package com.kizuna.features.practice.dto;

import java.time.OffsetDateTime;
import java.util.List;

/** Phản hồi khi tệp đề còn lỗi: danh sách lỗi theo dòng để cán bộ học vụ sửa rồi tải lại. */
public record PracticeImportErrorResponse(boolean success, String message, List<PracticeImportProblem> details, OffsetDateTime timestamp) {
    public static PracticeImportErrorResponse of(List<PracticeImportProblem> problems) {
        return new PracticeImportErrorResponse(false, "Tệp đề còn " + problems.size() + " lỗi, chưa lưu gì. Hãy sửa rồi tải lại.",
                problems, OffsetDateTime.now());
    }
}
