package com.kizuna.features.classroom.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import lombok.Builder;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Thông tin một lớp học. readOnly = lớp không còn hoạt động hoặc gia sư không có gói hội viên còn hiệu lực (FREE/EXPIRED).
 * Khóa học: courseStartDate, totalSessions (null = lớp cũ, lịch lặp hằng tuần), startedSessions (số buổi đã bắt đầu),
 * courseEndDate (ngày buổi cuối, null nếu không giới hạn số buổi).
 */
@Builder
public record ClassroomSummaryResponse(
        UUID spaceId,
        String title,
        LearningSpaceStatus status,
        UUID tutorId,
        String tutorName,
        UUID learnerId,
        String learnerName,
        OffsetDateTime createdAt,
        boolean readOnly,
        /** Gia sư của lớp đang hết gói hội viên (lớp đang hoạt động): học viên vẫn học / nộp bài, bài chờ gia sư gia hạn để chấm. */
        boolean tutorInactive,
        boolean canManage,
        long materialCount,
        List<ClassScheduleResponse> schedules,
        @JsonFormat(pattern = "yyyy-MM-dd") LocalDate courseStartDate,
        Integer totalSessions,
        int startedSessions,
        @JsonFormat(pattern = "yyyy-MM-dd") LocalDate courseEndDate,
        String learningMode,
        String meetingLink,
        String locationDetails,
        /** Lý do lớp đóng khi chưa bắt đầu (học viên từ chối / quá hạn xác nhận). */
        String statusNote,
        /** Lớp đang chờ học viên xác nhận: hạn xác nhận (tạo lớp + 24 giờ); null nếu không chờ. */
        OffsetDateTime confirmDeadline,
        /** Đề nghị đổi sang học trực tiếp / đổi địa điểm đang chờ học viên (hoặc kết quả từ chối / hết hạn gần đây, chỉ gia sư thấy). */
        ClassDeliveryChangeResponse deliveryChange,
        /** Lớp chờ xác nhận: chỗ khác với yêu cầu kết nối của học viên (lịch học / hình thức / địa điểm), rỗng nếu giống. */
        List<ConnectionChange> connectionChanges,
        /** Học viên đã đánh giá gia sư của lớp này (ở lớp này hoặc lớp khác với cùng gia sư). */
        boolean reviewed,
        /** Số sao / nhận xét của đánh giá đó, để hiện và điền sẵn khi sửa; null nếu chưa đánh giá. */
        Integer reviewRating,
        String reviewComment,
        /** Lớp đang hoạt động mà tài khoản gia sư đang bị Quản lý khóa (Tạm khóa / Cấm): chỉ để hiện dòng nhắc, không chặn. */
        boolean tutorLocked,
        /** Lớp đang hoạt động mà tài khoản học viên đang bị khóa: chỉ để hiện dòng nhắc phía gia sư, không chặn. */
        boolean learnerLocked) {
}
