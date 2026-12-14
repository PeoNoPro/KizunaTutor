package com.kizuna.features.classroom.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Đề nghị đổi hình thức học gần nhất của lớp, trả kèm thông tin lớp:
 * PENDING (chờ học viên trả lời tới expiresAt), hoặc DECLINED / EXPIRED trong 7 ngày gần đây để gia sư biết kết quả.
 */
public record ClassDeliveryChangeResponse(
        UUID requestId,
        String learningMode,
        String locationDetails,
        String status,
        String declineReason,
        OffsetDateTime expiresAt,
        OffsetDateTime respondedAt,
        OffsetDateTime createdAt,
        /** Link phòng học khi đề nghị chuyển sang online; null với đề nghị học trực tiếp. */
        String meetingLink) {
}
