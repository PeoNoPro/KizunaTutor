package com.kizuna.features.user_management.service;

import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.user_management.repository.ManagedUserRepository;
import com.kizuna.features.user_management.repository.ManagedUserRepository.LearnerClass;
import com.kizuna.features.user_management.repository.ManagedUserRepository.LearnerRequest;
import com.kizuna.features.user_management.repository.ManagedUserRepository.LearnerTrial;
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
 * FE-14: hệ quả với gia sư khi Quản lý khóa hoặc mở lại tài khoản học viên (bản đối xứng của {@link TutorLockEffects}).
 * <ul>
 *   <li>Khóa (Tạm khóa / Cấm): hủy buổi học thử chưa diễn ra và yêu cầu kết nối đang chờ của học viên, báo từng gia sư.
 *       Lớp đang học giữ nguyên trạng thái, chỉ báo gia sư lớp tạm ngưng / không thể tiếp tục.</li>
 *   <li>Mở lại từ Tạm khóa: báo gia sư các lớp đang học là lớp học lại bình thường. Yêu cầu đã hủy không khôi phục.</li>
 * </ul>
 * Thông báo không chứa lý do nội bộ hay lời nhắn Quản lý gửi riêng cho học viên; gửi trên luồng nền sau khi commit.
 */
@Slf4j
@Service
public class LearnerLockEffects {

    static final String TRIAL_PATH = "/tutor/connections";
    static final String DIRECT_PATH = "/tutor/connections?tab=direct";
    static final String CLASS_PATH = "/tutor/classrooms";
    static final String TRIAL_REASON = "Tự động hủy vì tài khoản học viên bị khóa";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy");
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ManagedUserRepository repository;
    private final NotificationEvents notifications;
    private final Executor executor;
    private final ExecutorService ownExecutor;

    @Autowired
    public LearnerLockEffects(ManagedUserRepository repository, NotificationEvents notifications) {
        this.repository = repository;
        this.notifications = notifications;
        this.ownExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "learner-lock-notify");
            thread.setDaemon(true);
            return thread;
        });
        this.executor = ownExecutor;
    }

    /** Cho test: truyền Runnable::run để gửi ngay trên luồng gọi. */
    public LearnerLockEffects(ManagedUserRepository repository, NotificationEvents notifications, Executor executor) {
        this.repository = repository;
        this.notifications = notifications;
        this.executor = executor;
        this.ownExecutor = null;
    }

    private record Pending(String eventKey, String type, String title, String content, String path, UUID tutorUserId) {
    }

    /** @param changeId mã riêng của lần đổi trạng thái, làm khóa sự kiện thông báo (xử lý lại không báo trùng). */
    public void apply(UUID learnerUserId, String learnerName, String fromStatus, String toStatus, UUID managerId, UUID changeId) {
        String name = learnerName == null || learnerName.isBlank() ? "" : " " + learnerName.strip();
        List<Pending> out = new ArrayList<>();
        if ("SUSPENDED".equals(toStatus) || "BANNED".equals(toStatus)) {
            onLocked(learnerUserId, name, toStatus, managerId, changeId, out);
        } else if ("ACTIVE".equals(toStatus) && "SUSPENDED".equals(fromStatus)) {
            onReopened(learnerUserId, name, changeId, out);
        }
        if (!out.isEmpty()) sendAfterCommit(out);
    }

    private void sendAfterCommit(List<Pending> out) {
        Runnable send = () -> executor.execute(() -> {
            for (Pending n : out) {
                try {
                    notifications.publish(n.eventKey(), n.type(), n.title(), n.content(), n.path(), List.of(n.tutorUserId()));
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

    private void onLocked(UUID learnerUserId, String name, String toStatus, UUID managerId, UUID changeId, List<Pending> out) {
        String why = "SUSPENDED".equals(toStatus) ? "đang tạm ngưng hoạt động trên KizunaTutor" : "đã ngừng hoạt động trên KizunaTutor";
        String key = "learner-lock:" + changeId + ":";

        int trials = 0;
        for (LearnerTrial trial : repository.openTrialsOfLearner(learnerUserId)) {
            if (!repository.cancelTrial(trial.asOpenTrial(), managerId, TRIAL_REASON)) continue;
            trials++;
            out.add(new Pending(key + "trial:" + trial.bookingId(), "TRIAL", "Buổi học thử đã bị hủy",
                    "Học viên" + name + " " + why + " nên buổi học thử lúc "
                            + trial.startTime().atZoneSameInstant(VN).format(WHEN)
                            + " đã bị hủy. Khung giờ này đã trống để học viên khác đặt.",
                    TRIAL_PATH, trial.tutorUserId()));
        }

        int requests = 0;
        for (LearnerRequest request : repository.pendingRequestsOfLearner(learnerUserId)) {
            if (!repository.cancelPendingRequest(request.requestId())) continue;
            requests++;
            out.add(new Pending(key + "request:" + request.requestId(), "CONNECTION", "Yêu cầu kết nối đã bị hủy",
                    "Học viên" + name + " " + why + " nên yêu cầu kết nối gửi tới bạn đã bị hủy.",
                    DIRECT_PATH, request.tutorUserId()));
        }

        List<LearnerClass> classes = repository.openClassesOfLearner(learnerUserId);
        for (LearnerClass space : classes) {
            String content = "SUSPENDED".equals(toStatus)
                    ? "Học viên" + name + " đang tạm ngưng hoạt động nên lớp \"" + space.title()
                            + "\" tạm ngưng. Bạn sẽ nhận thông báo khi học viên hoạt động trở lại."
                    : "Học viên" + name + " đã ngừng hoạt động trên KizunaTutor nên lớp \"" + space.title()
                            + "\" không thể tiếp tục. Vui lòng liên hệ bộ phận hỗ trợ nếu cần sắp xếp.";
            out.add(new Pending(key + "class:" + space.spaceId(), "CONNECTION",
                    "SUSPENDED".equals(toStatus) ? "Lớp học tạm ngưng" : "Lớp học không thể tiếp tục",
                    content, CLASS_PATH, space.tutorUserId()));
        }

        log.info("Khóa học viên {}: hủy {} buổi học thử, {} yêu cầu kết nối; báo {} lớp", learnerUserId, trials, requests, classes.size());
    }

    private void onReopened(UUID learnerUserId, String name, UUID changeId, List<Pending> out) {
        for (LearnerClass space : repository.openClassesOfLearner(learnerUserId)) {
            out.add(new Pending("learner-reopen:" + changeId + ":class:" + space.spaceId(), "CONNECTION", "Lớp học tiếp tục",
                    "Học viên" + name + " đã hoạt động trở lại. Lớp \"" + space.title() + "\" tiếp tục học như lịch.",
                    CLASS_PATH, space.tutorUserId()));
        }
    }
}
