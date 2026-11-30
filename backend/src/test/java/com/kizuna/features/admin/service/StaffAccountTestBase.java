package com.kizuna.features.admin.service;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.admin.dto.OperationsActor;
import com.kizuna.features.admin.repository.StaffAccountRepository;
import com.kizuna.features.admin.repository.StaffAccountRepository.Account;
import com.kizuna.features.admin.repository.StaffCredentialRepository;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.function.Executable;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Dữ liệu và mock dùng chung cho unit test FE-11 phần Admin quản lý tài khoản nhân viên (StaffAccountService).
 * Theo spec 011, mục "Chốt lại phân quyền nhân viên" ngày 2026-11-16: Admin tạo, sửa thông tin, đổi vai trò khi sửa,
 * khóa/mở, xóa mềm; chỉ trong ba vai trò nội bộ (Quản lý, Cán bộ học vụ, Chăm sóc khách hàng), không cấp quyền Admin.
 */
abstract class StaffAccountTestBase {
    static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final UUID STAFF = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    static final int ROLE_ADMIN = 1, ROLE_MANAGER = 2, ROLE_ACADEMIC = 3, ROLE_CS = 4, ROLE_INACTIVE = 9;
    static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-20T03:00:00Z");
    static final OffsetDateTime UPDATED = OffsetDateTime.parse("2026-11-19T08:00:00Z");
    static final String NO_PERMISSION = "Bạn không có quyền sử dụng chức năng này.";
    static final String CHANGED = "Tài khoản đã thay đổi. Vui lòng tải lại trước khi lưu.";
    static final String SELF_ROLE_OR_LOCK = "Không thay đổi vai trò hoặc khóa chính tài khoản đang sử dụng.";
    static final String LAST_ADMIN = "Cần giữ ít nhất một quản trị viên đang hoạt động.";
    static final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    final StaffAccountRepository staff = mock(StaffAccountRepository.class);
    final OperationsActorResolver actors = mock(OperationsActorResolver.class);
    final OperationsCommandExecutor locks = mock(OperationsCommandExecutor.class);
    final StaffCredentialService credentials = mock(StaffCredentialService.class);
    static final StaffCredentialService.Issued ISSUED = new StaffCredentialService.Issued("TamThoi@2026", "$2a$10$hashcuamatkhautam");
    /** Kiểm tra trùng số điện thoại (dev thêm vào StaffAccountService); mặc định mock trả "chưa ai dùng". */
    final com.kizuna.core.repository.UserRepository users = mock(com.kizuna.core.repository.UserRepository.class);
    final StaffAccountService service = new StaffAccountService(staff, actors, locks, credentials, mock(StaffCredentialRepository.class),
            Clock.fixed(NOW.toInstant(), ZoneOffset.UTC), users);

    {
        when(actors.requireAdmin()).thenReturn(new OperationsActor(ADMIN, "ROLE_ADMIN", "Quản trị viên", "admin@test.invalid", false));
        when(staff.activeRole(ROLE_ADMIN)).thenReturn("ROLE_ADMIN");
        when(staff.activeRole(ROLE_MANAGER)).thenReturn("ROLE_MANAGER");
        when(staff.activeRole(ROLE_ACADEMIC)).thenReturn("ROLE_ACADEMIC_OFFICER");
        when(staff.activeRole(ROLE_CS)).thenReturn("ROLE_CS_STAFF");
        when(staff.activeRole(ROLE_INACTIVE)).thenThrow(new BusinessException(400, "Vui lòng chọn vai trò nội bộ đang hoạt động."));
        when(staff.activeAdmins()).thenReturn(2L);
        when(credentials.prepare()).thenReturn(ISSUED);
    }

    /** Tài khoản id đang ở trạng thái status, vai trò roleId/role, cập nhật lần cuối lúc UPDATED. */
    void account(UUID id, String status, int roleId, String role, boolean mustChangePassword) {
        var a = new Account(id, "Nguyễn Minh Anh", "nhanvien01@example.com", "0901000001", status, UPDATED, roleId, role, true,
                mustChangePassword, "SENT", null);
        when(staff.get(eq(id), anyBoolean())).thenReturn(a);
    }

    void csStaff(String status) { account(STAFF, status, ROLE_CS, "ROLE_CS_STAFF", false); }

    void notAdmin() { when(actors.requireAdmin()).thenThrow(new BusinessException(403, NO_PERMISSION)); }

    static <T> Set<String> errors(T request) {
        var set = new HashSet<String>();
        validator.validate(request).forEach(v -> set.add(v.getMessage()));
        return set;
    }

    static BusinessException fails(int status, Executable call) {
        var error = assertThrows(BusinessException.class, call);
        assertEquals(status, error.status(), error.getMessage());
        return error;
    }

    /** Không ghi gì: không đổi thông tin, vai trò, trạng thái, mật khẩu; không ghi nhật ký; không gửi email. */
    void nothingSaved() {
        verify(staff, never()).update(any(), any(), any(), any(), any());
        verify(staff, never()).changeRole(any(), anyInt(), any());
        verify(staff, never()).changeStatus(any(), any(), any());
        verify(staff, never()).resetPassword(any(), any(), any());
        verify(staff, never()).softDelete(any(), any());
        verify(staff, never()).audit(any(), any(), any(), any(), any());
        verifyNoInteractions(credentials);
    }
}
