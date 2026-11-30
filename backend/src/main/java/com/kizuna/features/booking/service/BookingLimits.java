package com.kizuna.features.booking.service;

import com.kizuna.features.booking.entity.TrialBookingStatus;

import java.util.List;

/**
 * Giới hạn chống spam yêu cầu học thử / kết nối trực tiếp.
 * Đặt cố định trong code; khi cần cho admin chỉnh thì chuyển sang chính sách đặt lịch.
 */
public final class BookingLimits {

    private BookingLimits() {
    }

    /** Trạng thái được coi là "đang mở": mỗi cặp học viên - gia sư chỉ có tối đa 1 buổi học thử ở các trạng thái này. */
    public static final List<TrialBookingStatus> OPEN_TRIAL_STATUSES =
            List.of(TrialBookingStatus.PENDING, TrialBookingStatus.CONFIRMED, TrialBookingStatus.RESCHEDULED);

    /** Yêu cầu học thử tự hết hạn nếu gia sư chưa phản hồi sau chừng này giờ (tính từ lần gửi/đổi lịch gần nhất), hoặc khi tới giờ học. */
    public static final int TRIAL_RESPONSE_HOURS = 24;

    /**
     * Yêu cầu kết nối trực tiếp tự hết hạn nếu gia sư chưa phản hồi sau chừng này giờ.
     * Trong thời gian chờ, các buổi của yêu cầu GIỮ CHỖ nên không để quá lâu.
     */
    public static final int DIRECT_RESPONSE_HOURS = 24;

    /**
     * Gia sư đồng ý kết nối (ca hằng tuần) mà chưa tạo lớp học sau chừng này giờ thì kết nối tự hủy
     * và các ca được trả lại cho học viên khác đặt.
     */
    public static final int CLASS_CREATE_HOURS = 24;

    /** Học viên được xem lịch rảnh và chọn ngày bắt đầu học trong chừng này tuần (tính cả tuần hiện tại). */
    public static final int DIRECT_SCHEDULE_WEEKS = 2;

    /** Số buổi tối đa của một yêu cầu kết nối trực tiếp. */
    public static final int MAX_CONNECTION_SESSIONS = 12;

    /** Số buổi mặc định khi học viên không chọn. */
    public static final int DEFAULT_CONNECTION_SESSIONS = 8;

    /** Số lần tối đa một học viên đề xuất học thử NGOÀI lịch rảnh với cùng một gia sư trong 7 ngày. */
    public static final int OFF_SCHEDULE_PROPOSALS_PER_WEEK = 2;

    /** Bị gia sư từ chối thì phải chờ chừng này giờ mới được gửi lại cho đúng gia sư đó. */
    public static final int DECLINE_COOLDOWN_HOURS = 24;

    /**
     * Một học viên chỉ được có tối đa chừng này buổi học thử ĐANG MỞ (OPEN_TRIAL_STATUSES, với các gia sư khác nhau)
     * cùng lúc. Buổi đã hoàn thành / hủy / từ chối / hết hạn không tính.
     */
    public static final int MAX_ACTIVE_TRIALS_PER_LEARNER = 3;

    /** Gia sư đề nghị đổi giờ: học viên có chừng này giờ để chọn giờ khác; quá hạn thì yêu cầu đóng và báo gia sư. */
    public static final int RESCHEDULE_CHOICE_HOURS = 24;

    /** Học thử xong, học viên có chừng này ngày để quyết định học tiếp (gửi yêu cầu kết nối); quá hạn thì yêu cầu học thử đóng. */
    public static final int TRIAL_DECISION_DEADLINE_DAYS = 7;

    /** Trình độ trong hồ sơ học viên (BEGINNER, N5..N1) → nhãn hiển thị cho gia sư; null nếu chưa có. */
    public static String levelLabel(String currentLevel) {
        if (currentLevel == null || currentLevel.isBlank()) return null;
        String level = currentLevel.trim();
        return "BEGINNER".equalsIgnoreCase(level) ? "Mới bắt đầu" : level;
    }
}
