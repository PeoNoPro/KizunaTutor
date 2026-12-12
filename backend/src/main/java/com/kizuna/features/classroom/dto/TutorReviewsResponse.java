package com.kizuna.features.classroom.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Đánh giá học viên dành cho gia sư đang đăng nhập (trang Tổng quan gia sư). */
public record TutorReviewsResponse(BigDecimal avgRating, long totalReviews, List<Item> items) {

    public record Item(String learnerName, String learnerAvatarUrl, String courseName,
                       BigDecimal rating, String comment, Instant createdAt) {
    }
}
