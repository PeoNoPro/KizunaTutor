package com.kizuna.features.classroom.service;

import com.kizuna.features.classroom.dto.ClassroomCreateRequest;
import com.kizuna.features.classroom.dto.ClassroomSummaryResponse;
import com.kizuna.features.classroom.dto.EligibleLearnerResponse;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.util.CurrentActor;

import java.util.List;
import java.util.UUID;

/** FE-06: quản lý lớp học (UC-93 Access Classroom, UC-58 View Course). */
public interface ClassroomService {

    List<ClassroomSummaryResponse> listMine(CurrentActor actor);

    List<EligibleLearnerResponse> listEligibleLearners(CurrentActor actor);

    ClassroomSummaryResponse create(CurrentActor actor, ClassroomCreateRequest request);

    /** Học viên đồng ý lớp gia sư vừa tạo (PENDING_CONFIRM → ACTIVE). */
    ClassroomSummaryResponse confirm(CurrentActor actor, UUID spaceId);

    /** Học viên từ chối lớp gia sư vừa tạo, kèm lý do (PENDING_CONFIRM → CLOSED). */
    ClassroomSummaryResponse decline(CurrentActor actor, UUID spaceId, String reason);

    /** Gia sư hủy lớp mình vừa tạo khi học viên chưa xác nhận (PENDING_CONFIRM → CLOSED), để tạo lại lớp khác. */
    ClassroomSummaryResponse withdraw(CurrentActor actor, UUID spaceId);

    /** Đóng các lớp chờ xác nhận đã quá hạn (tác vụ nền). @return số lớp vừa đóng */
    int closeUnconfirmed();

    ClassroomSummaryResponse getDetail(CurrentActor actor, UUID spaceId);

    /** Gia sư của lớp đổi tên lớp (lớp đang hoạt động, gói hội viên còn hiệu lực). */
    ClassroomSummaryResponse rename(CurrentActor actor, UUID spaceId, String title);

    /** Gia sư sửa khóa học: tổng số buổi (không nhỏ hơn số buổi đã học), ngày bắt đầu (khi chưa có buổi nào diễn ra). */
    ClassroomSummaryResponse updateCourse(CurrentActor actor, UUID spaceId, com.kizuna.features.classroom.dto.ClassroomCourseRequest request);

    /** Gia sư đổi hình thức học của lớp (online + link phòng học, hoặc trực tiếp + địa điểm); báo cho học viên. */
    ClassroomSummaryResponse updateDelivery(CurrentActor actor, UUID spaceId, com.kizuna.features.classroom.dto.ClassroomDeliveryRequest request);

    /** Lớp mà người dùng là gia sư hoặc học viên; 404 nếu không tồn tại, 403 nếu không thuộc lớp. */
    LearningSpace loadAccessibleSpace(CurrentActor actor, UUID spaceId);

    /** Lớp mà người dùng là gia sư và lớp không ở chế độ chỉ xem; dùng cho tải lên/cập nhật tài liệu. */
    LearningSpace loadManageableSpace(CurrentActor actor, UUID spaceId);

    boolean isReadOnly(LearningSpace space);

    /**
     * Lớp mà gia sư được CHẤM ĐIỂM: lớp đang hoạt động hoặc đã hoàn thành (khóa học xong vẫn chấm được bài còn chờ),
     * gói hội viên còn hiệu lực. Không cho thay đổi nội dung khác.
     */
    LearningSpace loadGradableSpace(CurrentActor actor, UUID spaceId);

    /** true = không được chấm điểm trong lớp này (lớp đã đóng / tạm dừng, hoặc gia sư hết gói hội viên). */
    boolean isGradeLocked(LearningSpace space);
}
