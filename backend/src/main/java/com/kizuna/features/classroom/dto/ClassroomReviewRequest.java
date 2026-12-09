package com.kizuna.features.classroom.dto;

/** Học viên đánh giá gia sư sau khóa học: rating 1–5 (bắt buộc), comment không bắt buộc. */
public record ClassroomReviewRequest(Integer rating, String comment) {
}
