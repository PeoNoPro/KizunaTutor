package com.kizuna.features.booking.service;

import com.kizuna.features.booking.dto.request.CreateConnectionRequestDTO;
import com.kizuna.features.booking.dto.request.RespondConnectionRequestDTO;
import com.kizuna.features.booking.dto.response.ConnectionRequestResponseDTO;
import org.springframework.data.domain.Page;

import java.util.UUID;

/** Kết nối gia sư trực tiếp, không cần học thử: học viên chọn ca hằng tuần trong lịch rảnh, gia sư duyệt. */
public interface ConnectionRequestService {

    ConnectionRequestResponseDTO createDirectRequest(String learnerEmail, CreateConnectionRequestDTO request);

    Page<ConnectionRequestResponseDTO> getMyDirectRequests(String userEmail, String status, int page, int size);

    ConnectionRequestResponseDTO respond(String tutorEmail, UUID requestId, RespondConnectionRequestDTO request);

    ConnectionRequestResponseDTO cancel(String learnerEmail, UUID requestId);

    /** Lý do học viên chưa gửi được yêu cầu kết nối tới gia sư này (để trang gia sư khóa nút); null nếu gửi được. */
    String directBlockReason(String learnerEmail, UUID tutorId);

    /**
     * Quan hệ hiện tại giữa học viên và gia sư, để trang gia sư hiện trạng thái thay cho nút đặt lịch:
     * STUDYING (lớp đang mở / chờ xác nhận / đã kết nối chưa mở lớp), PENDING_DIRECT (yêu cầu kết nối đang chờ),
     * TRIAL_OPEN (buổi học thử đang chờ / đã chốt), NONE.
     */
    String relationStatus(String learnerEmail, UUID tutorId);

    /** Như relationStatus cho mọi gia sư có quan hệ với học viên (1 query), để danh sách gia sư gắn nhãn: {tutorId: status}. Thêm TRIAL_DONE = đã học thử xong (khóa nút học thử). */
    java.util.Map<String, String> relationsOfLearner(String learnerEmail);

    /** Lịch bận của học viên (lớp đang mở, ca đã được đồng ý chưa mở lớp, học thử đang chờ / đã chốt) để lịch chọn giờ tô xám. */
    java.util.Map<String, Object> learnerSchedule(String learnerEmail);

    /**
     * Chuyển các yêu cầu kết nối trực tiếp gia sư chưa phản hồi quá 24 giờ sang EXPIRED.
     * @return số yêu cầu vừa hết hạn
     */
    int expireStaleDirectRequests();

    /**
     * Gia sư có buổi học kết nối sắp tới (đã đồng ý / đang chờ còn hạn) trong ca hằng tuần này không.
     * dayOfWeek: 1 = Chủ nhật ... 7 = Thứ Bảy.
     */
    boolean hasUpcomingSessionsInSlot(UUID tutorId, Integer dayOfWeek, java.time.LocalTime startTime, java.time.LocalTime endTime);
}
