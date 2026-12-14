package com.kizuna.core.entity;

import lombok.Getter;

/**
 * Định nghĩa chuẩn 6 Actor trong hệ thống KizunaTutor.
 * Ánh xạ chính xác giữa Enum, Route điều hướng, Tên hiển thị Badge và Phong cách màu sắc Figma.
 */
@Getter
public enum RoleEnum {
    ROLE_ADMIN("ROLE_ADMIN", "/admin/dashboard", "Quản Trị Viên"),
    ROLE_MANAGER("ROLE_MANAGER", "/manager/dashboard", "Quản Lý Vận Hành"),
    ROLE_CS_STAFF("ROLE_CS_STAFF", "/cs/dashboard", "Chăm Sóc Khách Hàng"),
    ROLE_ACADEMIC_OFFICER("ROLE_ACADEMIC_OFFICER", "/academic/dashboard", "Cán Bộ Học Vụ"),
    ROLE_TUTOR("ROLE_TUTOR", "/tutor/dashboard", "Gia Sư Kizuna"),
    ROLE_LEARNER("ROLE_LEARNER", "/pages/home/", "Học Viên");

    private final String roleName;
    private final String dashboardRoute;
    private final String badgeText;

    RoleEnum(String roleName, String dashboardRoute, String badgeText) {
        this.roleName = roleName;
        this.dashboardRoute = dashboardRoute;
        this.badgeText = badgeText;
    }

    /**
     * Tìm kiếm RoleEnum theo chuỗi roleName (ví dụ "ROLE_ADMIN", "ADMIN")
     */
    public static RoleEnum fromString(String roleStr) {
        if (roleStr == null) return ROLE_LEARNER;
        String normalized = roleStr.trim().toUpperCase();
        if (!normalized.startsWith("ROLE_")) {
            normalized = "ROLE_" + normalized;
        }
        for (RoleEnum r : values()) {
            if (r.name().equalsIgnoreCase(normalized) || r.roleName.equalsIgnoreCase(normalized)) {
                return r;
            }
        }
        return ROLE_LEARNER;
    }
}
