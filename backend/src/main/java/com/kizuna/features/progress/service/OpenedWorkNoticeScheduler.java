package com.kizuna.features.progress.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tác vụ nền (mỗi phút): bài tập và đề làm trực tiếp có hẹn giờ mở vừa tới giờ mở → báo học viên "Có bài mới".
 * Lúc giao bài có hẹn giờ thì chưa báo, vì học viên chưa thấy bài. Mỗi bài chỉ báo một lần (mã sự kiện cố định).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OpenedWorkNoticeScheduler {

    private final AssignmentService assignmentService;
    private final OnlineExerciseService onlineExerciseService;

    @Scheduled(fixedDelay = 60 * 1000L, initialDelay = 60 * 1000L)
    public void notifyOpenedWork() {
        try {
            int n = assignmentService.notifyOpened();
            if (n > 0) log.info("Notified {} assignment(s) that reached their open time", n);
        } catch (Exception e) {
            log.warn("Không thể báo bài tập vừa tới giờ mở: {}", e.getMessage());
        }
        try {
            int n = onlineExerciseService.notifyOpened();
            if (n > 0) log.info("Notified {} online exercise(s) that reached their open time", n);
        } catch (Exception e) {
            log.warn("Không thể báo bài làm trực tiếp vừa tới giờ mở: {}", e.getMessage());
        }
    }
}
