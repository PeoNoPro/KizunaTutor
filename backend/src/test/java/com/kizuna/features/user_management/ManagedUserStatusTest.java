package com.kizuna.features.user_management;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.user_management.dto.UpdateUserStatusRequest;
import com.kizuna.features.user_management.repository.ManagedUserRepository;
import com.kizuna.features.user_management.repository.ManagedUserRepository.Account;
import com.kizuna.features.user_management.service.UserStatusMailService;
import com.kizuna.features.user_management.service.impl.UserManagementServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit test FE-11/FE-14: tạm khóa / mở lại tài khoản Học viên, Gia sư - UserManagementServiceImpl.updateStatus(id, request, managerId).
 * Trạng thái đích phải là ACTIVE / SUSPENDED / BANNED; không đổi tài khoản chờ kích hoạt; so expectedStatus để không ghi đè;
 * lý do nội bộ không bắt buộc; ghi nhật ký và gửi email cho người dùng sau khi đổi. Repository và mail đều là mock.
 * (Kiểm quyền Quản lý nằm ở controller/SecurityConfig nên không còn nằm trong service.)
 */
class ManagedUserStatusTest {
    private static final UUID MANAGER = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-20T08:00:00+07:00");
    private static final String CHANGED_ELSEWHERE = "Trạng thái tài khoản vừa được thay đổi. Vui lòng tải lại trước khi cập nhật.";

    private final ManagedUserRepository repository = mock(ManagedUserRepository.class);
    private final UserStatusMailService mail = mock(UserStatusMailService.class);
    private final UserManagementServiceImpl service = new UserManagementServiceImpl(repository, mail, new ObjectMapper(), mock(com.kizuna.features.user_management.service.TutorLockEffects.class));

    @BeforeEach
    void setUp() {
        when(repository.statusHistory(any(), anyInt())).thenReturn(List.of());
        when(repository.tutorProfile(any())).thenReturn(Optional.empty());
        when(repository.learnerProfile(any())).thenReturn(Optional.empty());
    }

    private static Account account(String role, String status) {
        return new Account(USER, "Nguyễn Văn A", "a@test.invalid", null, null, role, status, NOW, NOW, null);
    }

    /** Tài khoản USER có vai trò role, trạng thái trước khi đổi before; sau khi đổi đọc lại thấy trạng thái after. */
    private void account(String role, String before, String after) {
        when(repository.findAccount(USER)).thenReturn(Optional.of(account(role, before)), Optional.of(account(role, after)));
    }

    private static UpdateUserStatusRequest request(String status, String expected, String reason, String message) {
        return new UpdateUserStatusRequest(status, expected, reason, message);
    }

    private static BusinessException fails(int status, Executable call) {
        var error = assertThrows(BusinessException.class, call);
        assertEquals(status, error.status(), error.getMessage());
        return error;
    }

    private void nothingSaved() {
        verify(repository, never()).updateStatus(any(), any(), any());
        verify(repository, never()).insertAudit(any(), any(), any());
        verifyNoInteractions(mail);
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Suspend an active learner with a reason -> Suspended, audit logged, email sent")
    void utcid01_suspendLearner() {
        account("ROLE_LEARNER", "ACTIVE", "SUSPENDED");
        when(repository.updateStatus(USER, "ACTIVE", "SUSPENDED")).thenReturn(1);

        var result = service.updateStatus(USER, request("SUSPENDED", "ACTIVE", "Spam tin nhắn cho gia sư.", "Tài khoản bị tạm khóa."), MANAGER);

        verify(repository).updateStatus(USER, "ACTIVE", "SUSPENDED");
        verify(repository).insertAudit(eq(MANAGER), eq(USER), anyString());
        verify(mail).statusChangedAfterCommit("a@test.invalid", "Nguyễn Văn A", "SUSPENDED", "Tài khoản bị tạm khóa.");
        assertEquals("Tạm khóa", result.accountStatusLabel());
        assertEquals("Học viên", result.categoryLabel());
    }

    @Test @DisplayName("UTCID02: Reactivate a suspended tutor -> Active, audit logged, email sent")
    void utcid02_reactivateTutor() {
        account("ROLE_TUTOR", "SUSPENDED", "ACTIVE");
        when(repository.updateStatus(USER, "SUSPENDED", "ACTIVE")).thenReturn(1);

        var result = service.updateStatus(USER, request("ACTIVE", "SUSPENDED", "Đã xác minh lại thông tin.", null), MANAGER);

        verify(repository).insertAudit(eq(MANAGER), eq(USER), anyString());
        verify(mail).statusChangedAfterCommit(eq("a@test.invalid"), eq("Nguyễn Văn A"), eq("ACTIVE"), isNull());
        assertEquals("Đang hoạt động", result.accountStatusLabel());
        assertEquals("Gia sư", result.categoryLabel());
    }

    @Test @DisplayName("UTCID03: Reason with leading/trailing spaces -> trimmed reason saved in audit")
    void utcid03_reasonIsTrimmed() {
        account("ROLE_LEARNER", "ACTIVE", "SUSPENDED");
        when(repository.updateStatus(USER, "ACTIVE", "SUSPENDED")).thenReturn(1);

        service.updateStatus(USER, request("SUSPENDED", "ACTIVE", "   Vi phạm nội quy.   ", null), MANAGER);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(repository).insertAudit(eq(MANAGER), eq(USER), json.capture());
        assertTrue(json.getValue().contains("\"reason\":\"Vi phạm nội quy.\""), json.getValue());
    }

    @Test @DisplayName("UTCID04: Status sent in lower case -> normalised and accepted")
    void utcid04_statusIsCaseInsensitive() {
        account("ROLE_LEARNER", "ACTIVE", "SUSPENDED");
        when(repository.updateStatus(USER, "ACTIVE", "SUSPENDED")).thenReturn(1);

        service.updateStatus(USER, request("suspended", "active", "Lý do", null), MANAGER);

        verify(repository).updateStatus(USER, "ACTIVE", "SUSPENDED");
    }

    @Test @DisplayName("UTCID05: Permanently ban an active tutor (BANNED is an allowed target) -> Banned")
    void utcid05_banTutor() {
        account("ROLE_TUTOR", "ACTIVE", "BANNED");
        when(repository.updateStatus(USER, "ACTIVE", "BANNED")).thenReturn(1);

        var result = service.updateStatus(USER, request("BANNED", "ACTIVE", "Gian lận nhiều lần.", null), MANAGER);

        verify(repository).insertAudit(eq(MANAGER), eq(USER), anyString());
        assertEquals("Khóa vĩnh viễn", result.accountStatusLabel());
    }

    @Test @DisplayName("UTCID06: Reason is only spaces (optional since 2026-11-23) -> accepted, reason saved as null")
    void utcid06_blankReasonIsAllowed() {
        account("ROLE_LEARNER", "ACTIVE", "SUSPENDED");
        when(repository.updateStatus(USER, "ACTIVE", "SUSPENDED")).thenReturn(1);

        service.updateStatus(USER, request("SUSPENDED", "ACTIVE", "   ", null), MANAGER);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(repository).insertAudit(eq(MANAGER), eq(USER), json.capture());
        assertTrue(json.getValue().contains("\"reason\":null"), json.getValue());
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID07: Target status not allowed ('PENDING') -> 400 'Trạng thái mới không hợp lệ.'")
    void utcid07_unsupportedTarget() {
        assertEquals("Trạng thái mới không hợp lệ.", fails(400, () -> service.updateStatus(USER, request("PENDING", "ACTIVE", "Lý do", null), MANAGER)).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Target status unknown ('DELETED') -> 400")
    void utcid08_unknownTarget() {
        assertEquals("Trạng thái mới không hợp lệ.", fails(400, () -> service.updateStatus(USER, request("DELETED", "ACTIVE", "Lý do", null), MANAGER)).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID09: Suspend an already suspended account -> 400 'Tài khoản đã ở trạng thái này.'")
    void utcid09_sameStatus() {
        account("ROLE_LEARNER", "SUSPENDED", "SUSPENDED");
        assertEquals("Tài khoản đã ở trạng thái này.", fails(400, () -> service.updateStatus(USER, request("SUSPENDED", "SUSPENDED", "Lý do", null), MANAGER)).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID10: Change a pending (not activated) account -> 400, nothing saved")
    void utcid10_pendingAccount() {
        account("ROLE_TUTOR", "PENDING", "PENDING");
        assertEquals("Tài khoản chưa hoàn tất đăng ký nên chưa thể đổi trạng thái.",
                fails(400, () -> service.updateStatus(USER, request("SUSPENDED", "PENDING", "Lý do", null), MANAGER)).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID11: Another manager just changed the status (stale expectedStatus) -> 409, nothing overwritten")
    void utcid11_staleExpectedStatus() {
        account("ROLE_LEARNER", "SUSPENDED", "SUSPENDED");
        assertEquals(CHANGED_ELSEWHERE, fails(409, () -> service.updateStatus(USER, request("BANNED", "ACTIVE", "Lý do", null), MANAGER)).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID12: expectedStatus not sent -> 409")
    void utcid12_missingExpectedStatus() {
        account("ROLE_LEARNER", "ACTIVE", "SUSPENDED");
        assertEquals(CHANGED_ELSEWHERE, fails(409, () -> service.updateStatus(USER, request("SUSPENDED", null, "Lý do", null), MANAGER)).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID13: Status changed between read and update (0 rows updated) -> 409, no audit, no email")
    void utcid13_updateAffectsNoRow() {
        account("ROLE_LEARNER", "ACTIVE", "ACTIVE");
        when(repository.updateStatus(USER, "ACTIVE", "SUSPENDED")).thenReturn(0);

        assertEquals(CHANGED_ELSEWHERE, fails(409, () -> service.updateStatus(USER, request("SUSPENDED", "ACTIVE", "Lý do", null), MANAGER)).getMessage());

        verify(repository, never()).insertAudit(any(), any(), any());
        verifyNoInteractions(mail);
    }

    @Test @DisplayName("UTCID14: Account does not exist -> 404")
    void utcid14_notFound() {
        when(repository.findAccount(USER)).thenReturn(Optional.empty());
        assertEquals("Không tìm thấy tài khoản gia sư hoặc học viên này.",
                fails(404, () -> service.updateStatus(USER, request("SUSPENDED", "ACTIVE", "Lý do", null), MANAGER)).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID15: Account is a staff account (not learner/tutor) -> 404")
    void utcid15_staffAccount() {
        account("ROLE_CS_STAFF", "ACTIVE", "ACTIVE");
        fails(404, () -> service.updateStatus(USER, request("SUSPENDED", "ACTIVE", "Lý do", null), MANAGER));
        nothingSaved();
    }
}
