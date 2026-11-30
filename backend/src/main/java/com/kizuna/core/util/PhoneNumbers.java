package com.kizuna.core.util;

import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.repository.UserRepository;

import java.util.UUID;

/**
 * Số điện thoại tài khoản: chuẩn hóa và chặn trùng giữa các tài khoản.
 * Mọi chỗ ghi users.phone (hồ sơ học viên / gia sư, đặt lịch & kết nối, tài khoản nhân viên, nhập Excel,
 * hồ sơ cá nhân nhân viên, học vụ) đều kiểm tra qua đây để quy tắc trùng giống nhau.
 */
public final class PhoneNumbers {

    public static final String TAKEN_MESSAGE = "Số điện thoại này đã được liên kết với một tài khoản khác trong hệ thống.";

    /** userId giả cho tài khoản chưa tạo (không trùng ai) để truy vấn không phải xử lý null. */
    private static final UUID NO_USER = new UUID(0L, 0L);

    private PhoneNumbers() {
    }

    /** Bỏ ký tự không phải số; "84" + 9 số → "0" + 9 số. Rỗng → null. */
    public static String normalize(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.length() == 11 && digits.startsWith("84")) digits = "0" + digits.substring(2);
        return digits.isEmpty() ? null : digits;
    }

    /** Số đã thuộc một tài khoản khác (chưa xóa) chưa; userId = null khi đang tạo tài khoản mới. */
    public static boolean isUsedByOther(UserRepository users, String phone, UUID userId) {
        String normalized = normalize(phone);
        return normalized != null && users.existsOtherActiveUserWithPhone(normalized, userId == null ? NO_USER : userId);
    }

    /** Ném 409 với thông báo chung nếu số đã thuộc tài khoản khác. */
    public static void requireNotUsedByOther(UserRepository users, String phone, UUID userId) {
        if (isUsedByOther(users, phone, userId)) {
            throw new ConflictException(TAKEN_MESSAGE);
        }
    }
}
