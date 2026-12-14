package com.kizuna.features.admin.service;

import com.kizuna.features.admin.dto.StaffAccountRequests.Delete;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-11: Admin xóa tài khoản nhân viên - StaffAccountService.delete(id, Delete). (UC-116)
 * Xóa mềm (đánh dấu xóa + tạm khóa, giữ lịch sử); không xóa chính mình và tài khoản Quản trị viên;
 * bắt buộc lý do 1–2000 ký tự, ghi nhật ký DELETE; phiên bản cũ thì 409.
 */
class StaffAccountDeleteTest extends StaffAccountTestBase {

    private static Delete delete(String reason) { return new Delete(UPDATED, reason); }

    @Test @DisplayName("UTCID01: Xóa nhân viên Chăm sóc khách hàng đã nghỉ việc -> xóa mềm, ghi nhật ký DELETE kèm lý do")
    void utcid01_deleteCs() {
        csStaff("ACTIVE");
        var result = service.delete(STAFF, delete("Đã nghỉ việc."));
        verify(staff).softDelete(eq(STAFF), any());
        verify(staff).audit(eq(ADMIN), eq(STAFF), eq("DELETE"), eq("Đã nghỉ việc."), any());
        assertEquals(true, result.get("deleted"));
    }

    @Test @DisplayName("UTCID02: Xóa tài khoản Quản lý đang tạm khóa -> xóa mềm được")
    void utcid02_deleteSuspendedManager() {
        account(STAFF, "SUSPENDED", ROLE_MANAGER, "ROLE_MANAGER", false);
        service.delete(STAFF, delete("Hết hợp đồng."));
        verify(staff).softDelete(eq(STAFF), any());
    }

    @Test @DisplayName("UTCID03: Lý do đúng 2000 ký tự (biên trên) -> hợp lệ")
    void utcid03_reason2000() {
        assertTrue(errors(delete("a".repeat(2000))).isEmpty());
    }

    @Test @DisplayName("UTCID04: Lý do 2001 ký tự (vượt biên) -> 'Lý do tối đa 2000 ký tự.'")
    void utcid04_reason2001() {
        assertEquals(Set.of("Lý do tối đa 2000 ký tự."), errors(delete("a".repeat(2001))));
    }

    @Test @DisplayName("UTCID05: Không nhập lý do -> 'Vui lòng nhập lý do xóa.'")
    void utcid05_blankReason() {
        assertEquals(Set.of("Vui lòng nhập lý do xóa."), errors(delete("  ")));
    }

    @Test @DisplayName("UTCID06: Admin xóa chính mình -> 400 'Không xóa chính tài khoản đang sử dụng.'")
    void utcid06_deleteSelf() {
        account(ADMIN, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", false);
        assertEquals("Không xóa chính tài khoản đang sử dụng.", fails(400, () -> service.delete(ADMIN, delete("Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID07: Xóa tài khoản Quản trị viên khác -> 400 'Không xóa tài khoản Quản trị viên.'")
    void utcid07_deleteAdmin() {
        account(STAFF, "ACTIVE", ROLE_ADMIN, "ROLE_ADMIN", false);
        assertEquals("Không xóa tài khoản Quản trị viên.", fails(400, () -> service.delete(STAFF, delete("Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Tài khoản vừa được sửa (phiên bản cũ) -> 409")
    void utcid08_staleVersion() {
        csStaff("ACTIVE");
        assertEquals(CHANGED, fails(409, () -> service.delete(STAFF, new Delete(UPDATED.minusMinutes(1), "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID09: Người thao tác không phải Admin -> 403")
    void utcid09_notAdmin() {
        notAdmin();
        csStaff("ACTIVE");
        assertEquals(NO_PERMISSION, fails(403, () -> service.delete(STAFF, delete("Lý do"))).getMessage());
        nothingSaved();
    }
}
