package com.kizuna.features.payment.service;

import com.kizuna.core.entity.TutorState;
import com.kizuna.features.payment.entity.PaymentTransactionStatus;
import com.kizuna.features.payment.entity.TutorMembershipState;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Nhãn tiếng Việt cho mọi mã trạng thái FE-09 (không để mã nội bộ lên giao diện).
 */
public final class MembershipLabels {

    public static final DateTimeFormatter DATE_VN = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private MembershipLabels() {
    }

    public static String transactionStatus(PaymentTransactionStatus status, boolean stale) {
        if (status == null) {
            return "Không xác định";
        }
        return switch (status) {
            // 2026-12-10: quá 15 phút mà cổng chưa báo thì hiển thị "Thất bại" (trong DB vẫn PENDING để IPN muộn vẫn ghi nhận);
            // 2026-12-12: cũng vậy khi đã có giao dịch mới hơn cho cùng gói (tham số stale = đã bỏ dở)
            case PENDING -> stale ? "Thất bại" : "Chờ thanh toán";
            case SUCCESS -> "Thành công";
            case FAILED -> "Thất bại";
            case REFUNDED -> "Đã hoàn tiền";
        };
    }

    /** Nhãn của một bản ghi hội viên theo ngày hiện tại. */
    public static String membershipStatus(TutorMembershipState status, LocalDate startDate, LocalDate endDate, LocalDate today) {
        if (status == null) {
            return "Không xác định";
        }
        return switch (status) {
            case ACTIVE -> {
                if (endDate != null && endDate.isBefore(today)) {
                    yield "Đã hết hạn";
                }
                if (startDate != null && startDate.isAfter(today)) {
                    yield "Đã gia hạn, bắt đầu từ " + startDate.format(DATE_VN);
                }
                yield "Đang hiệu lực";
            }
            case EXPIRED -> "Đã hết hạn";
            case CANCELLED -> "Đã hủy";
        };
    }

    public static String planActive(boolean active) {
        return active ? "Đang mở bán" : "Ngừng bán";
    }

    public static String tutorState(TutorState state) {
        if (state == null) {
            return "Không xác định";
        }
        return switch (state) {
            case APPROVED_UNPAID -> "Đã duyệt, chưa kích hoạt gói";
            case ACTIVE_PAID -> "Đang hoạt động";
            default -> state.getDisplayName();
        };
    }
}
