package com.kizuna.features.classroom.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tác vụ nền (mỗi 5 phút): lớp gia sư tạo mà học viên chưa xác nhận quá 24 giờ → đóng, báo cả gia sư và học viên
 * (lớp có người mở trang thì đã được đóng ngay lúc mở, xem ClassroomServiceImpl.closeExpiredOf);
 * đề nghị đổi hình thức học quá 24 giờ chưa trả lời → hết hạn, báo gia sư; lớp đã kết thúc / đóng → hủy đề nghị đang chờ.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClassConfirmExpiryScheduler {

    private final ClassroomService classroomService;

    @Scheduled(fixedDelay = 5 * 60 * 1000L, initialDelay = 45 * 1000L)
    public void closeUnconfirmedClasses() {
        try {
            int closed = classroomService.closeUnconfirmed();
            if (closed > 0) log.info("Closed {} class(es) not confirmed by the learner in time", closed);
        } catch (Exception e) {
            log.warn("Không thể đóng lớp học chưa được học viên xác nhận: {}", e.getMessage());
        }
        try {
            int closed = classroomService.closeStaleDeliveryRequests();
            if (closed > 0) log.info("Closed {} class delivery change request(s)", closed);
        } catch (Exception e) {
            log.warn("Không thể đóng đề nghị đổi hình thức học quá hạn: {}", e.getMessage());
        }
    }
}
