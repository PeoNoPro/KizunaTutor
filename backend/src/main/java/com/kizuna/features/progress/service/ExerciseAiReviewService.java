package com.kizuna.features.progress.service;

import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.dto.ExerciseAiReviewResponse;

import java.util.List;
import java.util.UUID;

/**
 * FE-15: AI gợi ý chấm câu tự gõ của bài làm trực tiếp. AI chỉ gợi ý; điểm chính thức vẫn do gia sư lưu bằng
 * chức năng chấm của FE-07. FE-18: AI chỉ chấm khi gia sư bấm, mỗi lần bấm trừ 1 lượt AI của gia sư.
 */
public interface ExerciseAiReviewService {

    /** Gợi ý từng câu của một lượt — chỉ gia sư của lớp. */
    List<ExerciseAiReviewResponse> list(CurrentActor actor, UUID spaceId, UUID exerciseId, UUID attemptId);

    /** Gia sư nhờ AI gợi ý chấm các câu tự gõ chờ chấm của lượt (trừ 1 lượt AI nếu có câu phải gọi AI). */
    List<ExerciseAiReviewResponse> request(CurrentActor actor, UUID spaceId, UUID exerciseId, UUID attemptId);

    /** Cho AI chấm lại các câu "chưa chấm được" / bị treo — tính lượt như request. */
    List<ExerciseAiReviewResponse> retry(CurrentActor actor, UUID spaceId, UUID exerciseId, UUID attemptId);
}
