package com.kizuna.features.classroom.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tác vụ nền (mỗi 5 phút): lớp đang hoạt động đã học xong buổi cuối → "Đã hoàn thành", báo cả gia sư và học viên.
 * Lớp có người mở trang thì đã được chuyển ngay lúc mở; tác vụ này để thông báo kết thúc không phải chờ ai mở trang.
 * Mỗi lớp chỉ báo một lần vì chỉ chuyển từ ACTIVE (khóa thông báo cố định theo lớp).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClassCompletionScheduler {

    private final ClassroomService classroomService;

    @Scheduled(fixedDelay = 5 * 60 * 1000L, initialDelay = 75 * 1000L)
    public void completeFinishedClasses() {
        try {
            int done = classroomService.completeFinishedClasses();
            if (done > 0) log.info("Completed {} finished class(es)", done);
        } catch (Exception e) {
            log.warn("Không thể chuyển lớp đã học xong sang hoàn thành: {}", e.getMessage());
        }
    }
}
