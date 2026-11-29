package com.kizuna.features.admin.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Nhật ký hệ thống, nhóm "Người dùng": kết quả khóa/mở tài khoản hiện "trạng thái trước → sau" bằng tiếng Việt. */
class OperationsAuditLogUserLabelTest {
    @Test @DisplayName("Khóa tài khoản: Đang hoạt động → Tạm khóa")
    void suspend() { assertEquals("Đang hoạt động → Tạm khóa", OperationsAuditLogService.statusChange("ACTIVE>SUSPENDED")); }

    @Test @DisplayName("Mở lại và cấm tài khoản")
    void reactivateAndBan() {
        assertEquals("Tạm khóa → Đang hoạt động", OperationsAuditLogService.statusChange("SUSPENDED>ACTIVE"));
        assertEquals("Đang hoạt động → Bị cấm", OperationsAuditLogService.statusChange("ACTIVE>BANNED"));
    }

    @Test @DisplayName("Thiếu dữ liệu trạng thái -> chỉ ghi Đã lưu")
    void missingData() {
        assertEquals("Đã lưu", OperationsAuditLogService.statusChange(null));
        assertEquals("Đã lưu", OperationsAuditLogService.statusChange("ACTIVE"));
    }
}
