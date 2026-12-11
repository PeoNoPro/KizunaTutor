package com.kizuna.features.classroom.entity;



import com.kizuna.core.entity.*;
import com.kizuna.core.entity.BaseEntity;
import com.kizuna.core.entity.User;
import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
public enum LearningSpaceStatus {
    ACTIVE,
    /**
     * Chỉ giữ cho khớp kiểu enum learning_space_status_enum trên DB. Nghiệp vụ KHÔNG có trạng thái tạm dừng lớp:
     * không chỗ nào đặt giá trị này và không được liệt kê vào các nhóm trạng thái.
     */
    @Deprecated
    PAUSED,
    COMPLETED, CLOSED,
    /** Gia sư vừa tạo lớp, chờ học viên xác nhận (24 giờ) rồi mới thành ACTIVE. */
    PENDING_CONFIRM
}
