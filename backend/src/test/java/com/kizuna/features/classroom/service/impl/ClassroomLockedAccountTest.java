package com.kizuna.features.classroom.service.impl;

import com.kizuna.core.entity.User;
import com.kizuna.core.entity.UserAccountStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Trang lớp hiện dòng nhắc "đang tạm ngưng" khi tài khoản gia sư / học viên bị Quản lý khóa; lớp vẫn hoạt động. */
class ClassroomLockedAccountTest {

    private static User user(UserAccountStatus status) {
        User u = new User();
        u.setAccountStatus(status);
        return u;
    }

    @Test
    void taiKhoanBiKhoa_hienNhac() {
        assertThat(ClassroomServiceImpl.isLockedAccount(user(UserAccountStatus.SUSPENDED))).isTrue();
        assertThat(ClassroomServiceImpl.isLockedAccount(user(UserAccountStatus.BANNED))).isTrue();
        assertThat(ClassroomServiceImpl.isLockedAccount(user(UserAccountStatus.LOCKED))).isTrue();
    }

    @Test
    void taiKhoanBinhThuong_khongNhac() {
        assertThat(ClassroomServiceImpl.isLockedAccount(user(UserAccountStatus.ACTIVE))).isFalse();
        assertThat(ClassroomServiceImpl.isLockedAccount(null)).isFalse();
    }
}
