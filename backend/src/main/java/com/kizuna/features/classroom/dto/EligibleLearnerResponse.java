package com.kizuna.features.classroom.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Học viên gia sư được phép mở lớp. learningMode / locationDetails: hình thức học và địa điểm học viên đã chọn
 * trong yêu cầu kết nối được nhận gần nhất (null nếu không có), để form tạo lớp điền sẵn.
 * slots: các ca hằng tuần học viên đã chọn trong yêu cầu đó; lớp tạo ra phải theo đúng các ca này
 * (gia sư chỉ chọn số buổi; ca có endTime thì thời lượng cố định theo môn). Rỗng = kết nối kiểu cũ, gia sư tự xếp lịch.
 * allowedModes: hình thức gia sư được chọn khi tạo lớp. Có learningMode thì chỉ đúng hình thức đó (khóa như lịch học);
 * kết nối kiểu cũ thì theo bài đăng của gia sư (ONLINE / OFFLINE / cả hai; chưa có bài đăng = cả hai).
 * lastUnconfirmedAt: lớp gần nhất với học viên này đã tự đóng vì quá hạn xác nhận lúc nào (null nếu không phải),
 * để form tạo lớp nhắc gia sư liên hệ học viên trước khi tạo lại.
 */
public record EligibleLearnerResponse(UUID learnerId, String fullName, String email, String avatarUrl,
                                      String learningMode, String locationDetails, List<Slot> slots,
                                      List<String> allowedModes, OffsetDateTime lastUnconfirmedAt) {

    public EligibleLearnerResponse(UUID learnerId, String fullName, String email, String avatarUrl,
                                   String learningMode, String locationDetails, List<Slot> slots,
                                   List<String> allowedModes) {
        this(learnerId, fullName, email, avatarUrl, learningMode, locationDetails, slots, allowedModes, null);
    }

    public EligibleLearnerResponse(UUID learnerId, String fullName, String email, String avatarUrl,
                                   String learningMode, String locationDetails, List<Slot> slots) {
        this(learnerId, fullName, email, avatarUrl, learningMode, locationDetails, slots,
                learningMode == null ? List.of("ONLINE", "OFFLINE") : List.of(learningMode), null);
    }

    /**
     * dayOfWeek theo quy ước lớp học: 1 = Thứ Hai ... 7 = Chủ nhật; startTime / endTime "HH:mm".
     * endTime theo thời lượng môn học viên chọn; null với yêu cầu cũ (gia sư tự chọn giờ kết thúc).
     */
    public record Slot(int dayOfWeek, String startTime, String endTime) {
    }

    public EligibleLearnerResponse(UUID learnerId, String fullName, String email, String avatarUrl) {
        this(learnerId, fullName, email, avatarUrl, null, null, List.of(), List.of("ONLINE", "OFFLINE"), null);
    }
}
