package com.kizuna.features.booking.service;

import com.kizuna.features.booking.dto.request.CancelTrialBookingRequestDTO;
import com.kizuna.features.booking.dto.request.CreateTrialBookingRequestDTO;
import com.kizuna.features.booking.dto.request.RescheduleTrialBookingRequestDTO;
import com.kizuna.features.booking.dto.request.RespondTrialBookingRequestDTO;
import com.kizuna.features.booking.dto.response.TrialBookingResponseDTO;
import org.springframework.data.domain.Page;

import java.util.UUID;

public interface TrialBookingService {

    /**
     * Học viên đăng ký học thử 1-1 (User Story 1 - P1)
     */
    TrialBookingResponseDTO createTrialBooking(String userEmail, CreateTrialBookingRequestDTO request);

    /** Lý do học viên chưa đặt được học thử với gia sư này (để trang gia sư khóa nút); null nếu đặt được. */
    String trialBlockReason(String learnerEmail, UUID tutorId);

    /** Thời lượng (phút) và thời gian tối thiểu đặt trước (giờ) của buổi học thử, theo cấu hình hiện hành. */
    java.util.Map<String, Integer> currentTrialPolicy();

    /**
     * Gia sư tiếp nhận và xử lý yêu cầu: Chấp nhận hoặc Từ chối (User Story 2 - P1)
     */
    TrialBookingResponseDTO respondTrialBooking(String userEmail, UUID bookingId, RespondTrialBookingRequestDTO request);

    /**
     * Lấy danh sách lịch học thử của người dùng hiện tại (User Story 3 - P2)
     */
    Page<TrialBookingResponseDTO> getMyTrialBookings(String userEmail, String status, int page, int size);

    /**
     * Xem chi tiết 1 buổi học thử (User Story 3 - P2)
     */
    TrialBookingResponseDTO getTrialBookingDetail(String userEmail, UUID bookingId);

    /**
     * Hủy buổi học thử trước giờ học (User Story 4 - P3)
     */
    TrialBookingResponseDTO cancelTrialBooking(String userEmail, UUID bookingId, CancelTrialBookingRequestDTO request);

    /**
     * Đổi lịch / dời lịch học thử sang khung giờ mới (SRS 5.3, UC-34)
     */
    TrialBookingResponseDTO rescheduleTrialBooking(String userEmail, UUID bookingId, RescheduleTrialBookingRequestDTO request);

    /**
     * Xác nhận hoàn thành buổi học thử (chuyển sang COMPLETED)
     */
    TrialBookingResponseDTO completeTrialBooking(String userEmail, UUID bookingId);

    /**
     * Học viên quyết định KHÔNG học tiếp sau buổi học thử đã hoàn thành: đóng yêu cầu của buổi học thử.
     * (Học tiếp = học viên gửi yêu cầu kết nối trực tiếp, gia sư chấp nhận.)
     */
    TrialBookingResponseDTO declineContinueAfterTrial(String userEmail, UUID bookingId);

    /**
     * Đóng yêu cầu của các buổi học thử đã xong quá TRIAL_DECISION_DEADLINE_DAYS ngày mà học viên chưa quyết định (tác vụ nền).
     * @return số yêu cầu vừa đóng
     */
    int expireUndecidedTrials();

    /**
     * Chuyển các yêu cầu học thử đang chờ đã quá hạn sang EXPIRED (gia sư chưa phản hồi sau 48 giờ, hoặc đã tới giờ học).
     * @return số yêu cầu vừa hết hạn
     */
    int expireStalePendingTrials();

    /** Chuyển các buổi học thử đã xác nhận mà đã qua giờ kết thúc sang COMPLETED (chạy bởi tác vụ nền). */
    void completeEndedTrials();

    /**
     * Kiểm tra xem gia sư có lịch học thử nào đang PENDING hoặc CONFIRMED trong ca này không
     */
    boolean hasActiveBookingsInSlot(UUID tutorId, Integer dayOfWeek, java.time.LocalTime startTime, java.time.LocalTime endTime);
}

