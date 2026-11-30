package com.kizuna.features.notification.unit;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.admin.dto.OperationsActor;
import com.kizuna.features.admin.service.OperationsActorResolver;
import com.kizuna.features.notification.repository.NotificationDispatchRepository;
import com.kizuna.features.notification.repository.NotificationDispatchRepository.Dispatch;
import com.kizuna.features.notification.service.NotificationBroadcastService;
import com.kizuna.features.notification.service.NotificationBroadcastService.BroadcastRequest;
import org.junit.jupiter.api.function.Executable;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Dữ liệu và mock dùng chung cho unit test FE-12 phần gửi thông báo nhóm (NotificationBroadcastService).
 * Đồng hồ cố định 09/11/2026 10:00 (giờ Việt Nam) để kiểm tra biên hẹn giờ.
 */
abstract class BroadcastUnitTestBase {
    static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final UUID MANAGER = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    static final UUID OTHER_MANAGER = UUID.fromString("00000000-0000-0000-0000-0000000000a3");
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-09T03:00:00Z"), ZoneId.of("Asia/Ho_Chi_Minh"));
    static final OffsetDateTime NOW = OffsetDateTime.now(CLOCK);

    static final OperationsActor ADMIN_ACTOR = new OperationsActor(ADMIN, "ROLE_ADMIN", "Quản trị viên", "admin@test.invalid", false);
    static final OperationsActor MANAGER_ACTOR = new OperationsActor(MANAGER, "ROLE_MANAGER", "Quản lý A", "ql-a@test.invalid", false);

    static final String INVALID = "Vui lòng kiểm tra thông tin đã nhập.";
    static final String NOT_SENDER = "Chỉ Quản trị viên và Quản lý được gửi thông báo.";
    static final String UNAVAILABLE = "Tạm thời chưa xử lý được yêu cầu gửi thông báo. Vui lòng thử lại sau.";

    final NotificationDispatchRepository dispatches = mock(NotificationDispatchRepository.class);
    final OperationsActorResolver actors = mock(OperationsActorResolver.class);
    final NotificationBroadcastService service = new NotificationBroadcastService(dispatches, actors, CLOCK);

    /** Đăng nhập bằng tài khoản này (Quản trị viên hoặc Quản lý). */
    void as(OperationsActor actor) { when(actors.requireBroadcaster()).thenReturn(actor); }

    /** Tài khoản không phải Quản trị viên / Quản lý: bộ kiểm quyền trả 403 như bản thật. */
    void notSender() { when(actors.requireBroadcaster()).thenThrow(new BusinessException(403, NOT_SENDER)); }

    static DataAccessResourceFailureException dbDown() { return new DataAccessResourceFailureException("Mất kết nối cơ sở dữ liệu"); }

    /** Gửi theo nhóm vai trò, không khẩn. */
    static BroadcastRequest toRoles(String title, String content, List<String> roles, List<String> channels, OffsetDateTime at, UUID key) {
        return new BroadcastRequest(title, content, "SYSTEM", "ROLES", roles, channels, false, at, key);
    }

    static BroadcastRequest toTutors(OffsetDateTime at, UUID key) {
        return toRoles("Bảo trì hệ thống", "Hệ thống bảo trì lúc 22 giờ.", List.of("ROLE_TUTOR"), List.of("IN_APP"), at, key);
    }

    /** Thông báo khẩn toàn hệ thống, chỉ chọn kênh Email (hệ thống tự thêm kênh Trong ứng dụng). */
    static BroadcastRequest urgentToAll(UUID key) {
        return new BroadcastRequest("Sự cố đăng nhập", "Đang khắc phục.", "SYSTEM", "ALL", null, List.of("EMAIL"), true, null, key);
    }

    /** Đợt gửi đã lưu, khớp nội dung với toTutors(at, key). */
    static Dispatch storedTutors(UUID id, UUID creator, OffsetDateTime at, OffsetDateTime frozenAt, String status) {
        return new Dispatch(id, creator, "Người tạo", "SYSTEM", "Bảo trì hệ thống", "Hệ thống bảo trì lúc 22 giờ.", false, "ROLES",
                List.of("ROLE_TUTOR"), List.of("IN_APP"), at, NOW, frozenAt, 3, frozenAt == null ? null : 3, status);
    }

    static String chars(int n) { return "a".repeat(n); }

    static BusinessException fails(int status, Executable call) {
        var error = assertThrows(BusinessException.class, call);
        assertEquals(status, error.status(), error.getMessage());
        return error;
    }

    /** Không lưu gì: không tạo đợt gửi, không chốt người nhận. */
    void nothingSaved() {
        verify(dispatches, never()).insert(any());
        verify(dispatches, never()).freeze(any());
    }
}
