package com.kizuna.features.user_management.service;

import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.user_management.repository.ManagedUserRepository;
import com.kizuna.features.user_management.repository.ManagedUserRepository.OpenClass;
import com.kizuna.features.user_management.repository.ManagedUserRepository.OpenTrial;
import com.kizuna.features.user_management.repository.ManagedUserRepository.PendingRequest;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * FE-14: hệ quả với học viên khi Quản lý khóa hoặc mở lại tài khoản gia sư. Chạy trong transaction đổi trạng thái.
 * <ul>
 *   <li>Khóa (Tạm khóa / Cấm): hủy buổi học thử chưa diễn ra (chờ xác nhận hoặc đã hẹn) và yêu cầu kết nối đang chờ,
 *       báo từng học viên. Lớp đang học giữ nguyên trạng thái, chỉ báo học viên lớp tạm ngưng.</li>
 *   <li>Mở lại từ Tạm khóa: báo học viên các lớp đang học là lớp học lại bình thường. Yêu cầu đã hủy không khôi phục.</li>
 * </ul>
 * Thông báo không chứa lý do nội bộ hay lời nhắn Quản lý gửi riêng cho gia sư.
 * <p>Hủy yêu cầu chạy trong transaction đổi trạng thái. Thông báo (mỗi cái khoảng 10 câu SQL) gửi trên luồng nền
 * <b>sau khi commit</b> để Quản lý không phải chờ; rollback thì không gửi, lỗi gửi chỉ ghi log.
 */
@Slf4j
@Service
public class TutorLockEffects {

    static final String TRIAL_PATH = "/pages/learner-requests/?tab=trial";
    static final String DIRECT_PATH = "/pages/learner-requests/?tab=direct";
    static final String CLASS_PATH = "/learner/connections";
    static final String TRIAL_REASON = "Tự động hủy vì tài khoản gia sư bị khóa";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy");
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ManagedUserRepository repository;
    private final NotificationEvents notifications;
    private final Executor executor;
    private final ExecutorService ownExecutor;

    @Autowired
    public TutorLockEffects(ManagedUserRepository repository, NotificationEvents notifications) {
        this.repository = repository;
        this.notifications = notifications;
        this.ownExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "tutor-lock-notify");
            thread.setDaemon(true);
            return thread;
        });
        this.executor = ownExecutor;
    }

    /** Cho test: truyền Runnable::run để gửi ngay trên luồng gọi. */
    public TutorLockEffects(ManagedUserRepository repository, NotificationEvents notifications, Executor executor) {
        this.repository = repository;
        this.notifications = notifications;
        this.executor = executor;
        this.ownExecutor = null;
    }

    private record Pending(String eventKey, String type, String title, String content, String path, UUID learnerUserId) {
    }

    /**
     * @param changeId mã riêng của lần đổi trạng thái này, dùng làm khóa sự kiện thông báo (xử lý lại không báo trùng).
     */
    public void apply(UUID tutorUserId, String tutorName, String fromStatus, String toStatus, UUID managerId, UUID changeId) {
        String name = tutorName == null || tutorName.isBlank() ? "của bạn" : tutorName.strip();
        List<Pending> out = new ArrayList<>();
        if ("SUSPENDED".equals(toStatus) || "BANNED".equals(toStatus)) {
            onLocked(tutorUserId, name, toStatus, managerId, changeId, out);
        } else if ("ACTIVE".equals(toStatus) && "SUSPENDED".equals(fromStatus)) {
            onReopened(tutorUserId, name, changeId, out);
        }
        if (!out.isEmpty()) sendAfterCommit(out);
    }

    private void sendAfterCommit(List<Pending> out) {
        Runnable send = () -> executor.execute(() -> {
            for (Pending n : out) {
                try {
                    notifications.publish(n.eventKey(), n.type(), n.title(), n.content(), n.path(), List.of(n.learnerUserId()));
                } catch (RuntimeException e) {
                    log.warn("Chưa gửi được thông báo {}: {}", n.eventKey(), e.getClass().getSimpleName());
                }
            }
        });
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    @PreDestroy
    void shutdown() {
        if (ownExecutor != null) ownExecutor.shutdown();
    }

    private void onLocked(UUID tutorUserId, String name, String toStatus, UUID managerId, UUID changeId, List<Pending> out) {
        String why = "SUSPENDED".equals(toStatus) ? "đang tạm ngưng hoạt động trên KizunaTutor" : "đã ngừng hoạt động trên KizunaTutor";
        String key = "tutor-lock:" + changeId + ":";

        int trials = 0;
        for (OpenTrial trial : repository.openTrialsOfTutor(tutorUserId)) {
            if (!repository.cancelTrial(trial, managerId, TRIAL_REASON)) continue;
            trials++;
            out.add(new Pending(key + "trial:" + trial.bookingId(), "TRIAL", "Buổi học thử đã bị hủy",
                    "Gia sư " + name + " " + why + " nên buổi học thử lúc "
                            + trial.startTime().atZoneSameInstant(VN).format(WHEN)
                            + " đã bị hủy. Bạn có thể tìm và đặt học thử với gia sư khác.",
                    TRIAL_PATH, trial.learnerUserId()));
        }

        int requests = 0;
        for (PendingRequest request : repository.pendingRequestsOfTutor(tutorUserId)) {
            if (!repository.cancelPendingRequest(request.requestId())) continue;
            requests++;
            out.add(new Pending(key + "request:" + request.requestId(), "CONNECTION", "Yêu cầu kết nối đã bị hủy",
                    "Gia sư " + name + " " + why + " nên yêu cầu kết nối của bạn đã bị hủy. "
                            + "Bạn có thể gửi yêu cầu tới gia sư khác.",
                    DIRECT_PATH, request.learnerUserId()));
        }

        List<OpenClass> classes = repository.openClassesOfTutor(tutorUserId);
        for (OpenClass space : classes) {
            String content = "SUSPENDED".equals(toStatus)
                    ? "Gia sư " + name + " đang tạm ngưng hoạt động nên lớp \"" + space.title()
                            + "\" tạm ngưng. Bạn sẽ nhận thông báo khi lớp học lại."
                    : "Gia sư " + name + " đã ngừng hoạt động trên KizunaTutor nên lớp \"" + space.title()
                            + "\" không thể tiếp tục. Vui lòng liên hệ bộ phận hỗ trợ để được sắp xếp.";
            out.add(new Pending(key + "class:" + space.spaceId(), "CONNECTION",
                    "SUSPENDED".equals(toStatus) ? "Lớp học tạm ngưng" : "Lớp học không thể tiếp tục",
                    content, CLASS_PATH, space.learnerUserId()));
        }

        log.info("Khóa gia sư {}: hủy {} buổi học thử, {} yêu cầu kết nối; báo {} lớp", tutorUserId, trials, requests, classes.size());
    }

    private void onReopened(UUID tutorUserId, String name, UUID changeId, List<Pending> out) {
        for (OpenClass space : repository.openClassesOfTutor(tutorUserId)) {
            out.add(new Pending("tutor-reopen:" + changeId + ":class:" + space.spaceId(), "CONNECTION", "Lớp học tiếp tục",
                    "Gia sư " + name + " đã hoạt động trở lại. Lớp \"" + space.title() + "\" tiếp tục học như lịch.",
                    CLASS_PATH, space.learnerUserId()));
        }
    }
}
