package com.kizuna.features.progress.dto;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Bài tập trong danh sách.
 * attachments: các tệp đề bài (tối đa 10).
 * allowLate: gia sư cho nộp muộn sau hạn nộp (mặc định bật).
 * canSubmit: học viên chưa nộp và còn được nộp (còn hạn, hoặc quá hạn nhưng bài cho nộp muộn).
 * canEditSubmission: học viên đã nộp, chưa được chấm, và còn hạn (hoặc quá hạn nhưng cho nộp muộn) → được sửa bài nộp.
 */
@Builder
public record AssignmentSummaryResponse(
        UUID assignmentId,
        String title,
        String description,
        OffsetDateTime dueDate,
        BigDecimal totalPoints,
        List<FileAttachmentResponse> attachments,
        OffsetDateTime createdAt,
        boolean dueOver,
        OffsetDateTime opensAt,
        boolean opened,
        boolean allowLate,
        SubmissionState submissionState,
        int attemptCount,
        BigDecimal grade,
        boolean canSubmit,
        boolean canEditSubmission,
        boolean canGrade,
        /** Gia sư còn sửa được điểm đã chấm (trong 3 ngày kể từ lần chấm đầu). */
        boolean canRegrade,
        /** Hạn sửa điểm (lần chấm đầu + 3 ngày); null nếu chưa chấm. */
        OffsetDateTime regradeDeadline,
        boolean canEdit) {
}
