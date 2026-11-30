package com.kizuna.features.classroom.dto;

import java.util.List;
import java.util.UUID;

/**
 * Học viên gia sư được phép mở lớp. learningMode / locationDetails: hình thức học và địa điểm học viên đã chọn
 * trong yêu cầu kết nối được nhận gần nhất (null nếu không có), để form tạo lớp điền sẵn.
 * slots: các ca hằng tuần học viên đã chọn trong yêu cầu đó; lớp tạo ra phải theo đúng các ca này
 * (gia sư chỉ chọn số buổi; ca có endTime thì thời lượng cố định theo môn). Rỗng = kết nối kiểu cũ, gia sư tự xếp lịch.
 */
public record EligibleLearnerResponse(UUID learnerId, String fullName, String email, String avatarUrl,
                                      String learningMode, String locationDetails, List<Slot> slots) {

    /**
     * dayOfWeek theo quy ước lớp học: 1 = Thứ Hai ... 7 = Chủ nhật; startTime / endTime "HH:mm".
     * endTime theo thời lượng môn học viên chọn; null với yêu cầu cũ (gia sư tự chọn giờ kết thúc).
     */
    public record Slot(int dayOfWeek, String startTime, String endTime) {
    }

    public EligibleLearnerResponse(UUID learnerId, String fullName, String email, String avatarUrl) {
        this(learnerId, fullName, email, avatarUrl, null, null, List.of());
    }
}
