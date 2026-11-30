package com.kizuna.features.practice.util;

/** Chuyển giá trị đọc từ DB sang dạng trả về cho giao diện. */
public final class PracticeValues {
    private PracticeValues() { }

    /** Ngày đầu tháng thi thành dạng {@code YYYY-MM}; null nếu để trống. */
    public static String month(Object value) { return value == null ? null : value.toString().substring(0, 7); }
}
