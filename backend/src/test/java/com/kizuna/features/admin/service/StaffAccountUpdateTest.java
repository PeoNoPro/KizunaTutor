package com.kizuna.features.admin.service;

import com.kizuna.features.admin.dto.StaffAccountRequests.Update;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-11: Admin sửa thông tin và đổi vai trò nhân viên - StaffAccountService.update(id, Update).
 * Spec 011 (chốt 2026-11-16): đổi vai trò chỉ giữa Quản lý, Cán bộ học vụ, Chăm sóc khách hàng; không cấp Admin,
 * không tự đổi vai trò / email của mình, giữ ít nhất một Admin; bắt buộc lý do, ghi nhật ký; phiên bản cũ thì 409.
 */
class StaffAccountUpdateTest extends StaffAccountTestBase {

    private static Update update(String email, Integer roleId, String reason) {
        return new Update("Nguyễn Minh Anh", email, "0901000001", roleId, UPDATED, reason);
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Sửa họ tên, số điện thoại, giữ vai trò -> lưu thông tin, ghi nhật ký UPDATE kèm lý do")
    void utcid01_updateInfo() {
        csStaff("ACTIVE");
        service.update(STAFF, new Update("  Nguyễn Minh Anh B ", "nhanvien01@example.com", " 0909 ", ROLE_CS, UPDATED, "Sai chính tả họ tên."));
        verify(staff).update(eq(STAFF), eq("Nguyễn Minh Anh B"), eq("nhanvien01@example.com"), eq("0909"), any());
        verify(staff, never()).changeRole(any(), anyInt(), any());
        verify(staff).audit(eq(ADMIN), eq(STAFF), eq("UPDATE"), eq("Sai chính tả họ tên."), any());
    }

    @Test @DisplayName("UTCID02: Đổi vai trò Chăm sóc khách hàng -> Cán bộ học vụ -> đổi vai trò, ghi nhật ký ROLE")
    void utcid02_csToAcademic() {
        csStaff("ACTIVE");
        service.update(STAFF, update("nhanvien01@example.com", ROLE_ACADEMIC, "Điều chuyển sang bộ phận học vụ."));
        verify(staff).changeRole(eq(STAFF), eq(ROLE_ACADEMIC), any());
        verify(staff).audit(eq(ADMIN), eq(STAFF), eq("ROLE"), eq("Điều chuyển sang bộ phận học vụ."), any());
    }

    @Test @DisplayName("UTCID03: Đề bạt Cán bộ học vụ -> Quản lý -> đổi vai trò được")
    void utcid03_academicToManager() {
        account(STAFF, "ACTIVE", ROLE_ACADEMIC, "ROLE_ACADEMIC_OFFICER", false);
        service.update(STAFF, update("nhanvien01@example.com", ROLE_MANAGER, "Quyết định bổ nhiệm số 15/QĐ."));
        verify(staff).changeRole(eq(STAFF), eq(ROLE_MANAGER), any());
    }

    @Test @DisplayName("UTCID04: Email viết hoa, có khoảng trắng -> lưu email chữ thường, đã bỏ khoảng trắng")
    void utcid04_emailNormalized() {
        csStaff("ACTIVE");
        service.update(STAFF, update("  NhanVien01@Example.COM ", ROLE_CS, "Cập nhật email."));
        verify(staff).update(eq(STAFF), any(), eq("nhanvien01@example.com"), any(), any());
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID05: Đổi vai trò nhân viên thành Quản trị viên -> 400 'Không cấp quyền Quản trị viên…'")
    void utcid05_grantAdmin() {
        csStaff("ACTIVE");
        assertEquals("Không cấp quyền Quản trị viên và chỉ chọn vai trò nhân viên nội bộ.",
                fails(400, () -> service.update(STAFF, update("nhanvien01@example.com", ROLE_ADMIN, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID06: Đổi vai trò của một Quản trị viên khác (còn 2 Admin) -> 400 'Chỉ đổi vai trò cho nhân viên Quản lý, Cán bộ học vụ hoặc Chăm sóc khách hàng.'")
    void utcid06_changeAdminRole() {
        account(STAFF, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", false);
        assertEquals("Chỉ đổi vai trò cho nhân viên Quản lý, Cán bộ học vụ hoặc Chăm sóc khách hàng.",
                fails(400, () -> service.update(STAFF, update("nhanvien01@example.com", ROLE_MANAGER, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID07: Đổi vai trò của Quản trị viên cuối cùng còn hoạt động -> 400 'Cần giữ ít nhất một quản trị viên đang hoạt động.'")
    void utcid07_lastAdmin() {
        account(STAFF, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", false);
        when(staff.activeAdmins()).thenReturn(1L);
        assertEquals(LAST_ADMIN, fails(400, () -> service.update(STAFF, update("nhanvien01@example.com", ROLE_MANAGER, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Admin tự đổi vai trò của chính mình -> 400 'Không thay đổi vai trò hoặc khóa chính tài khoản đang sử dụng.'")
    void utcid08_ownRole() {
        account(ADMIN, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", false);
        assertEquals(SELF_ROLE_OR_LOCK, fails(400, () -> service.update(ADMIN, update("nhanvien01@example.com", ROLE_MANAGER, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID09: Admin đổi email của chính mình -> 400 'Không đổi email của tài khoản đang sử dụng trong màn hình này.'")
    void utcid09_ownEmail() {
        account(ADMIN, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", false);
        assertEquals("Không đổi email của tài khoản đang sử dụng trong màn hình này.",
                fails(400, () -> service.update(ADMIN, update("moi@example.com", ROLE_ADMIN, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID10: Email mới đã thuộc tài khoản khác -> 400 'Email này đã được sử dụng…'")
    void utcid10_emailUsed() {
        csStaff("ACTIVE");
        when(staff.emailExists("cs@kizuna.vn", STAFF)).thenReturn(true);
        when(staff.lockedStaffEmails(List.of("cs@kizuna.vn"))).thenReturn(Set.of());
        assertEquals("Email này đã được sử dụng. Vui lòng chọn email khác.",
                fails(400, () -> service.update(STAFF, update("cs@kizuna.vn", ROLE_CS, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID11: Vai trò mới đã ngừng sử dụng -> 400")
    void utcid11_inactiveRole() {
        csStaff("ACTIVE");
        assertEquals("Vui lòng chọn vai trò nội bộ đang hoạt động.",
                fails(400, () -> service.update(STAFF, update("nhanvien01@example.com", ROLE_INACTIVE, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID12: Admin khác vừa sửa tài khoản (phiên bản cũ) -> 409 'Tài khoản đã thay đổi…'")
    void utcid12_staleVersion() {
        csStaff("ACTIVE");
        var stale = new Update("Nguyễn Minh Anh", "nhanvien01@example.com", null, ROLE_CS, UPDATED.minusMinutes(5), "Lý do");
        assertEquals(CHANGED, fails(409, () -> service.update(STAFF, stale)).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID13: Người thao tác không phải Admin -> 403")
    void utcid13_notAdmin() {
        notAdmin();
        csStaff("ACTIVE");
        assertEquals(NO_PERMISSION, fails(403, () -> service.update(STAFF, update("nhanvien01@example.com", ROLE_ACADEMIC, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID14: Không nhập lý do -> 'Vui lòng nhập lý do.' (kiểm tra nhập ở controller)")
    void utcid14_blankReason() {
        assertEquals(Set.of("Vui lòng nhập lý do."), errors(update("nhanvien01@example.com", ROLE_CS, "  ")));
    }
}
