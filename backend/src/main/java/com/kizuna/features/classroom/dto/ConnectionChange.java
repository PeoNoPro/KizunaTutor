package com.kizuna.features.classroom.dto;

import java.util.List;

/**
 * Một chỗ lớp chờ xác nhận khác với yêu cầu kết nối của học viên, để giao diện so sánh hai cột.
 * field: "Lịch học" / "Hình thức học" / "Địa điểm học"; requested: học viên chọn khi kết nối; actual: gia sư xếp.
 * Lịch học: mỗi phần tử một buổi "Thứ Ba 19:30–21:00" (cùng cách viết ở hai bên để so từng buổi).
 */
public record ConnectionChange(String field, List<String> requested, List<String> actual) {

    /** Câu gọn cho thông báo: "Lịch học: bạn chọn A, B; gia sư xếp C." */
    public String sentence() {
        return field + ": bạn chọn " + String.join(", ", requested) + "; gia sư xếp " + String.join(", ", actual) + ".";
    }
}
