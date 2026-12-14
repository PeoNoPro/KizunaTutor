package com.kizuna.features.booking.entity;

/**
 * Trạng thái yêu cầu kết nối học thử (connection_request_status_enum)
 */
public enum ConnectionRequestStatus {
    PENDING,
    ACCEPTED,
    DECLINED,
    CANCELLED,
    EXPIRED,
    /** Gia sư đề nghị học viên chọn giờ khác (kèm lý do); yêu cầu này đóng, học viên gửi yêu cầu mới. */
    RESCHEDULE_REQUESTED,
    /** Khóa học của kết nối đã học xong: kết nối đóng, muốn học tiếp thì học viên gửi yêu cầu mới. */
    COMPLETED
}

