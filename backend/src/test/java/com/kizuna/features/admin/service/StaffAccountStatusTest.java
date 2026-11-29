package com.kizuna.features.admin.service;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.admin.dto.StaffAccountRequests.Command;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-11: Admin khóa / mở khóa tài khoản nhân viên - StaffAccountService.status(id, Command).
 * Chỉ chuyển giữa Đang hoạt động và Tạm khóa; không khóa chính mình, giữ ít nhất một Admin; mở lại thì vai trò phải còn dùng;
 * bắt buộc lý do (1–2000 ký tự), ghi nhật ký STATUS; phiên bản cũ thì 409.
 */
class StaffAccountStatusTest extends StaffAccountTestBase {
    private static final String INVALID = "Vui lòng kiểm tra thông tin đã nhập.";

    private static Command lock(String reason) { return new Command("SUSPENDED", UPDATED, reason); }

    @Test @DisplayName("UTCID01: Khóa nhân viên Chăm sóc khách hàng đang hoạt động -> Tạm khóa, ghi nhật ký STATUS kèm lý do")
    void utcid01_lock() {
        csStaff("ACTIVE");
        service.status(STAFF, lock("Nghỉ việc từ 20/11."));
        verify(staff).changeStatus(eq(STAFF), eq("SUSPENDED"), any());
        verify(staff).audit(eq(ADMIN), eq(STAFF), eq("STATUS"), eq("Nghỉ việc từ 20/11."), any());
    }

    @Test @DisplayName("UTCID02: Mở khóa nhân viên đang tạm khóa -> Đang hoạt động, kiểm tra vai trò còn dùng")
    void utcid02_unlock() {
        csStaff("SUSPENDED");
        service.status(STAFF, new Command("ACTIVE", UPDATED, "Quay lại làm việc."));
        verify(staff).activeRole(ROLE_CS);
        verify(staff).changeStatus(eq(STAFF), eq("ACTIVE"), any());
    }

    @Test @DisplayName("UTCID03: Khóa một Quản trị viên khi hệ thống còn 2 Admin (biên) -> khóa được")
    void utcid03_lockAdminWhenTwo() {
        account(STAFF, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", false);
        service.status(STAFF, lock("Tạm ngưng quyền quản trị."));
        verify(staff).changeStatus(eq(STAFF), eq("SUSPENDED"), any());
    }

    @Test @DisplayName("UTCID04: Khóa Quản trị viên cuối cùng còn hoạt động -> 400 'Cần giữ ít nhất một quản trị viên đang hoạt động.'")
    void utcid04_lockLastAdmin() {
        account(STAFF, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", false);
        when(staff.activeAdmins()).thenReturn(1L);
        assertEquals(LAST_ADMIN, fails(400, () -> service.status(STAFF, lock("Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID05: Admin tự khóa chính mình -> 400 'Không thay đổi vai trò hoặc khóa chính tài khoản đang sử dụng.'")
    void utcid05_lockSelf() {
        account(ADMIN, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", false);
        assertEquals(SELF_ROLE_OR_LOCK, fails(400, () -> service.status(ADMIN, lock("Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID06: Mở khóa nhân viên có vai trò đã ngừng sử dụng -> 400, vẫn tạm khóa")
    void utcid06_unlockInactiveRole() {
        account(STAFF, "SUSPENDED", ROLE_INACTIVE, "ROLE_CS_STAFF", false);
        assertEquals("Vui lòng chọn vai trò nội bộ đang hoạt động.", fails(400, () -> service.status(STAFF, new Command("ACTIVE", UPDATED, "Lý do"))).getMessage());
        verify(staff, never()).changeStatus(any(), any(), any());
    }

    @Test @DisplayName("UTCID07: Trạng thái đích không cho phép ('BANNED') -> 400")
    void utcid07_unsupportedTarget() {
        csStaff("ACTIVE");
        assertEquals(INVALID, fails(400, () -> service.status(STAFF, new Command("BANNED", UPDATED, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Tài khoản đang Chờ kích hoạt -> 400, không đổi")
    void utcid08_pendingAccount() {
        csStaff("PENDING");
        assertEquals(INVALID, fails(400, () -> service.status(STAFF, lock("Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID09: Admin khác vừa sửa tài khoản (phiên bản cũ) -> 409")
    void utcid09_staleVersion() {
        csStaff("ACTIVE");
        assertEquals(CHANGED, fails(409, () -> service.status(STAFF, new Command("SUSPENDED", UPDATED.minusMinutes(1), "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID10: Người thao tác không phải Admin -> 403")
    void utcid10_notAdmin() {
        notAdmin();
        csStaff("ACTIVE");
        assertEquals(NO_PERMISSION, fails(403, () -> service.status(STAFF, lock("Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID11: Không nhập lý do -> 'Vui lòng nhập lý do.' (kiểm tra nhập ở controller)")
    void utcid11_blankReason() {
        assertEquals(Set.of("Vui lòng nhập lý do."), errors(lock(" ")));
    }
}
