package com.kizuna.features.notification.unit;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.notification.repository.NotificationInboxRepository;
import com.kizuna.features.notification.repository.NotificationInboxRepository.Account;
import com.kizuna.features.notification.repository.NotificationInboxRepository.Item;
import com.kizuna.features.notification.service.NotificationInboxService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.function.Executable;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Dữ liệu và mock dùng chung cho unit test FE-12 phần hộp thông báo cá nhân (NotificationInboxService).
 * Repository là mock nên không chạm DB thật; người đăng nhập đặt qua SecurityContext như khi chạy thật.
 */
abstract class InboxUnitTestBase {
    static final String EMAIL = "owner@test.invalid";
    static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID NOTIFICATION = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    static final OffsetDateTime RECEIVED = OffsetDateTime.parse("2026-11-20T08:00:00+07:00");

    static final String INVALID = "Vui lòng kiểm tra thông tin đã nhập.";
    static final String NOT_LOGGED_IN = "Vui lòng đăng nhập để tiếp tục.";
    static final String NO_ACCESS = "Tài khoản hiện không có quyền sử dụng chức năng này.";
    static final String MISSING = "Không tìm thấy thông báo hoặc thông báo đã bị xóa.";
    static final String UNAVAILABLE = "Tạm thời chưa tải được thông báo. Vui lòng thử lại sau.";

    final NotificationInboxRepository inbox = mock(NotificationInboxRepository.class);
    final NotificationInboxService service = new NotificationInboxService(inbox);

    /** Mặc định: học viên đang hoạt động đã đăng nhập, có 2 thông báo chưa đọc. */
    @BeforeEach
    void signIn() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(EMAIL, null, List.of()));
        when(inbox.activeAccount(EMAIL, null)).thenReturn(Optional.of(new Account(OWNER, "ROLE_LEARNER", "Học viên A", 2)));
    }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    /** Chưa đăng nhập. */
    void notLoggedIn() { SecurityContextHolder.clearContext(); }

    /** Tài khoản đã bị khóa hoặc không còn tồn tại. */
    void lockedAccount() { when(inbox.activeAccount(EMAIL, null)).thenReturn(Optional.empty()); }

    static DataAccessResourceFailureException dbDown() { return new DataAccessResourceFailureException("Mất kết nối cơ sở dữ liệu"); }

    static Item item(UUID id, String content, boolean read) {
        return new Item(id, "Yêu cầu hỗ trợ đã được giải quyết", content, "TICKET", RECEIVED, read, read ? RECEIVED.plusMinutes(5) : null, "/learner/support/tickets/1");
    }

    static BusinessException fails(int status, Executable call) {
        var error = assertThrows(BusinessException.class, call);
        assertEquals(status, error.status(), error.getMessage());
        return error;
    }
}
