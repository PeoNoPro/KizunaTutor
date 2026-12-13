package com.kizuna.features.user_management;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.dto.PageResponse;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.user_management.dto.UpdateUserStatusRequest;
import com.kizuna.features.user_management.repository.ManagedUserRepository;
import com.kizuna.features.user_management.repository.ManagedUserRepository.*;
import com.kizuna.features.user_management.service.UserStatusMailService;
import com.kizuna.features.user_management.service.impl.UserManagementServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của UserManagementService (FE-14 Manager quản lý tài khoản gia sư / học viên). */
class UserManagementServiceUnitTest {

    static final UUID USER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-13T08:00:00Z");

    ManagedUserRepository repository;
    UserStatusMailService mail;
    UserManagementServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = mock(ManagedUserRepository.class);
        mail = mock(UserStatusMailService.class);
        service = new UserManagementServiceImpl(repository, mail, new ObjectMapper());
        when(repository.statusHistory(any(), anyInt())).thenReturn(List.of());
        when(repository.tutorProfile(any())).thenReturn(Optional.empty());
        when(repository.learnerProfile(any())).thenReturn(Optional.empty());
        when(repository.list(any(), any(), any(), anyInt(), anyInt())).thenReturn(new Page(List.of(), 0));
    }

    static Account account(String role, String status) {
        return new Account(USER, "Nguyễn Văn A", "a@example.com", null, null, role, status, NOW, NOW, NOW);
    }

    void exists(String role, String status) {
        when(repository.findAccount(USER)).thenReturn(Optional.of(account(role, status)));
    }

    static int status(Throwable e) {
        return ((BusinessException) e).status();
    }

    void nothingWritten() {
        verify(repository, never()).updateStatus(any(), any(), any());
        verify(repository, never()).insertAudit(any(), any(), any());
        verifyNoInteractions(mail);
    }

    @Nested
    class ListAccounts {

        @Test
        void defaults() {
            when(repository.list(any(), any(), any(), anyInt(), anyInt())).thenReturn(new Page(
                    List.of(new AccountRow(USER, "A", "a@example.com", "ROLE_TUTOR", "SUSPENDED", NOW, NOW)), 21));
            PageResponse<?> page = service.list(null, "  ", null, -3, 15);
            verify(repository).list("ROLE_TUTOR", null, null, 0, 20);
            assertEquals(2, page.totalPages());
            var row = service.list(null, null, null, 0, 20).items().get(0);
            assertEquals("Tạm khóa", row.accountStatusLabel());
            assertEquals("Gia sư", row.categoryLabel());
        }

        @Test
        void learnerFilter() {
            service.list("learner", " 50%_a\\b ", "banned", 1, 50);
            verify(repository).list("ROLE_LEARNER", "BANNED", "%50\\%\\_a\\\\b%", 1, 50);
        }

        @Test
        void keywordCut() {
            service.list("TUTOR", "x".repeat(150), null, 0, 20);
            verify(repository).list("ROLE_TUTOR", null, "%" + "x".repeat(100) + "%", 0, 20);
        }

        @Test
        void pageSizes() {
            service.list("TUTOR", null, null, 0, 10);
            service.list("TUTOR", null, null, 0, 51);
            verify(repository).list("ROLE_TUTOR", null, null, 0, 10);
            verify(repository).list("ROLE_TUTOR", null, null, 0, 20);
        }

        @Test
        void empty() {
            PageResponse<?> page = service.list("TUTOR", "zzz", null, 0, 20);
            assertTrue(page.items().isEmpty());
            assertEquals(0, page.totalPages());
        }

        @Test
        void badFilters() {
            assertEquals("Nhóm người dùng không hợp lệ.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.list("MANAGER", null, null, 0, 20))).getMessage());
            assertEquals("Trạng thái lọc không hợp lệ.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.list("TUTOR", null, "LOCKED", 0, 20))).getMessage());
        }
    }

    @Nested
    class Detail {

        @Test
        void tutor() {
            exists("ROLE_TUTOR", "ACTIVE");
            when(repository.tutorProfile(USER)).thenReturn(Optional.of(new TutorRow(10001L, "Tiêu đề", 3, "N2", null, 0,
                    "ACTIVE_PAID", "0901234567", null, "Hà Nội", NOW)));
            var d = service.detail(USER);
            assertEquals("0901234567", d.phone());
            assertEquals("Đang Hoạt Động", d.tutorProfile().tutorStateLabel());
            assertEquals(List.of("SUSPENDED", "BANNED"), d.allowedStatuses().stream().map(o -> o.value()).toList());
        }

        @Test
        void learner() {
            exists("ROLE_LEARNER", "ACTIVE");
            when(repository.learnerProfile(USER)).thenReturn(Optional.of(new LearnerRow("N5", "N3", "Giao tiếp", "Hà Nội", null)));
            var d = service.detail(USER);
            assertEquals("N3", d.learnerProfile().targetLevel());
            assertNull(d.tutorProfile());
        }

        @Test
        void history() {
            exists("ROLE_TUTOR", "SUSPENDED");
            when(repository.statusHistory(USER, 20)).thenReturn(List.of(new AuditRow(NOW, null, "ACTIVE", "SUSPENDED", "Vi phạm", "Liên hệ")));
            var h = service.detail(USER).statusHistory().get(0);
            assertEquals("Tài khoản đã bị xóa", h.actorName());
            assertEquals("Tạm khóa", h.toStatusLabel());
        }

        @Test
        void pending() {
            exists("ROLE_LEARNER", "PENDING");
            var d = service.detail(USER);
            assertTrue(d.allowedStatuses().isEmpty());
            assertEquals("Tài khoản chưa hoàn tất đăng ký nên chưa thể đổi trạng thái.", d.statusChangeBlockedReason());
        }

        @Test
        void notManaged() {
            exists("ROLE_CS_STAFF", "ACTIVE");
            assertEquals(404, status(assertThrows(BusinessException.class, () -> service.detail(USER))));
            when(repository.findAccount(USER)).thenReturn(Optional.empty());
            assertEquals("Không tìm thấy tài khoản gia sư hoặc học viên này.", assertThrows(BusinessException.class, () -> service.detail(USER)).getMessage());
        }
    }

    @Nested
    class UpdateStatus {

        @Test
        void suspends() {
            exists("ROLE_TUTOR", "ACTIVE");
            when(repository.updateStatus(USER, "ACTIVE", "SUSPENDED")).thenReturn(1);
            service.updateStatus(USER, new UpdateUserStatusRequest("suspended", "ACTIVE", "  Vi phạm chính sách  ", "Liên hệ hỗ trợ"), MANAGER);
            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(repository).insertAudit(eq(MANAGER), eq(USER), json.capture());
            assertTrue(json.getValue().contains("\"reason\":\"Vi phạm chính sách\""));
            verify(mail).statusChangedAfterCommit("a@example.com", "Nguyễn Văn A", "SUSPENDED", "Liên hệ hỗ trợ");
        }

        @Test
        void reopens() {
            exists("ROLE_LEARNER", "SUSPENDED");
            when(repository.updateStatus(USER, "SUSPENDED", "ACTIVE")).thenReturn(1);
            service.updateStatus(USER, new UpdateUserStatusRequest("ACTIVE", "SUSPENDED", null, "   "), MANAGER);
            verify(repository).insertAudit(eq(MANAGER), eq(USER), contains("\"reason\":null"));
            verify(mail).statusChangedAfterCommit(anyString(), anyString(), eq("ACTIVE"), isNull());
        }

        @Test
        void sameStatus() {
            exists("ROLE_TUTOR", "BANNED");
            assertEquals("Tài khoản đã ở trạng thái này.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.updateStatus(USER, new UpdateUserStatusRequest("BANNED", "BANNED", null, null), MANAGER))).getMessage());
            nothingWritten();
        }

        @Test
        void pending() {
            exists("ROLE_LEARNER", "PENDING");
            assertEquals(400, status(assertThrows(BusinessException.class,
                    () -> service.updateStatus(USER, new UpdateUserStatusRequest("ACTIVE", "PENDING", null, null), MANAGER))));
            nothingWritten();
        }

        @Test
        void badTarget() {
            assertEquals("Trạng thái mới không hợp lệ.", withStatus(400, assertThrows(BusinessException.class,
                    () -> service.updateStatus(USER, new UpdateUserStatusRequest("PENDING", "ACTIVE", null, null), MANAGER))).getMessage());
            nothingWritten();
        }

        @Test
        void changedElsewhere() {
            exists("ROLE_TUTOR", "SUSPENDED");
            assertEquals(409, status(assertThrows(BusinessException.class,
                    () -> service.updateStatus(USER, new UpdateUserStatusRequest("BANNED", "ACTIVE", null, null), MANAGER))));
            nothingWritten();
        }

        @Test
        void raceLost() {
            exists("ROLE_TUTOR", "ACTIVE");
            when(repository.updateStatus(USER, "ACTIVE", "BANNED")).thenReturn(0);
            assertEquals(409, status(assertThrows(BusinessException.class,
                    () -> service.updateStatus(USER, new UpdateUserStatusRequest("BANNED", "ACTIVE", null, null), MANAGER))));
            verify(repository, never()).insertAudit(any(), any(), any());
            verifyNoInteractions(mail);
        }
    }

    /** Kiểm tra HTTP status của BusinessException rồi trả lại chính lỗi đó để kiểm tra tiếp. */
    static BusinessException withStatus(int status, BusinessException e) {
        assertEquals(status, e.status());
        return e;
    }
}
