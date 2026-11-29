package com.kizuna.features.classroom.entity;



import com.kizuna.core.entity.*;
import com.kizuna.core.entity.BaseEntity;
import com.kizuna.core.entity.User;
import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
public enum LearningSpaceStatus {
    ACTIVE, PAUSED, COMPLETED, CLOSED,
    /** Gia sư vừa tạo lớp, chờ học viên xác nhận (24 giờ) rồi mới thành ACTIVE. */
    PENDING_CONFIRM
}
