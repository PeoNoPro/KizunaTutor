package com.kizuna.features.progress.dto;

import com.kizuna.features.progress.dto.ExerciseDtos.ExerciseSummary;

import java.util.List;
import java.util.UUID;

/**
 * Bài tập của một lớp trong phản hồi GET /api/classrooms/homework (trang tổng hợp mọi lớp).
 * assignments / exercises giống hệt phản hồi của hai API theo lớp; error khác null khi riêng lớp này tải lỗi.
 */
public record HomeworkClassResponse(UUID spaceId,
                                    List<AssignmentSummaryResponse> assignments,
                                    List<ExerciseSummary> exercises,
                                    String error) {
}
