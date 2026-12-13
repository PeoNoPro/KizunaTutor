package com.kizuna.features.admin.service;

import com.kizuna.features.admin.dto.StaffAccountRequests.Resend;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-11: Admin cấp lại mật khẩu tạm qua email - StaffAccountService.resendCredentials(id, Resend). (UC-115)
 * Chỉ cấp lại cho tài khoản đang hoạt động, không phải chính mình; nhân viên đã đổi mật khẩu (quên mật khẩu) cần thêm lý do.
 * Mật khẩu tạm chỉ gửi tới email của nhân viên nên Admin không chiếm được tài khoản.
 */
class StaffAccountResendTest extends StaffAccountTestBase {

    @Test @DisplayName("UTCID01: Nhân viên đang hoạt động, chưa đổi mật khẩu lần đầu -> đặt lại mật khẩu tạm, ghi nhật ký, xếp email gửi")
    void utcid01_resend() {
        account(STAFF, "ACTIVE", ROLE_CS, "ROLE_CS_STAFF", true);
        service.resendCredentials(STAFF, new Resend(UPDATED));
        verify(staff).resetPassword(eq(STAFF), eq(ISSUED.hash()), any());
        verify(staff).audit(eq(ADMIN), eq(STAFF), eq("UPDATE"), eq("Cấp lại mật khẩu tạm qua email"), any());
        verify(credentials).enqueue(eq(STAFF), eq(ADMIN), any(), eq(ISSUED));
    }

    @Test @DisplayName("UTCID02: Nhân viên đã đổi mật khẩu (quên mật khẩu) + có lý do -> cấp lại mật khẩu tạm, ghi lý do vào nhật ký")
    void utcid02_forgotPasswordWithReason() {
        account(STAFF, "ACTIVE", ROLE_CS, "ROLE_CS_STAFF", false);
        service.resendCredentials(STAFF, new Resend(UPDATED, "  Nhân viên báo quên mật khẩu  "));
        verify(staff).resetPassword(eq(STAFF), eq(ISSUED.hash()), any());
        verify(staff).audit(eq(ADMIN), eq(STAFF), eq("UPDATE"), eq("Cấp lại mật khẩu tạm qua email (nhân viên quên mật khẩu): Nhân viên báo quên mật khẩu"), any());
        verify(credentials).enqueue(eq(STAFF), eq(ADMIN), any(), eq(ISSUED));
    }

    @Test @DisplayName("UTCID07: Nhân viên đã đổi mật khẩu nhưng thiếu lý do -> 400 'Vui lòng nhập lý do cấp lại mật khẩu.'")
    void utcid07_forgotPasswordWithoutReason() {
        account(STAFF, "ACTIVE", ROLE_CS, "ROLE_CS_STAFF", false);
        assertEquals("Vui lòng nhập lý do cấp lại mật khẩu.", fails(400, () -> service.resendCredentials(STAFF, new Resend(UPDATED, "   "))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID03: Tài khoản đang tạm khóa -> 409 'Chỉ cấp lại cho tài khoản đang hoạt động.'")
    void utcid03_suspended() {
        account(STAFF, "SUSPENDED", ROLE_CS, "ROLE_CS_STAFF", true);
        assertEquals("Chỉ cấp lại cho tài khoản đang hoạt động.", fails(409, () -> service.resendCredentials(STAFF, new Resend(UPDATED))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID04: Admin cấp lại cho chính mình -> 400 'Không cấp lại mật khẩu cho tài khoản đang sử dụng.'")
    void utcid04_self() {
        account(ADMIN, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", true);
        assertEquals("Không cấp lại mật khẩu cho tài khoản đang sử dụng.", fails(400, () -> service.resendCredentials(ADMIN, new Resend(UPDATED))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID05: Tài khoản vừa được sửa (phiên bản cũ) -> 409")
    void utcid05_staleVersion() {
        account(STAFF, "ACTIVE", ROLE_CS, "ROLE_CS_STAFF", true);
        assertEquals(CHANGED, fails(409, () -> service.resendCredentials(STAFF, new Resend(UPDATED.minusMinutes(1)))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID06: Người thao tác không phải Admin -> 403")
    void utcid06_notAdmin() {
        notAdmin();
        account(STAFF, "ACTIVE", ROLE_CS, "ROLE_CS_STAFF", true);
        assertEquals(NO_PERMISSION, fails(403, () -> service.resendCredentials(STAFF, new Resend(UPDATED))).getMessage());
        nothingSaved();
    }
}
