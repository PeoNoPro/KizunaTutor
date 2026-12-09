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

    /**
     * Học viên từ chối lớp gia sư vừa tạo, kèm lý do (PENDING_CONFIRM → CLOSED).
     * endConnection = true: không học nữa, kết nối chuyển sang CANCELLED; false: giữ kết nối để gia sư tạo lại lớp.
     */
    ClassroomSummaryResponse decline(CurrentActor actor, UUID spaceId, String reason, boolean endConnection);

    /** Học viên đánh giá gia sư (1–5 sao, nhận xét không bắt buộc) khi lớp đã hoàn thành; mỗi lớp một lần. */
    void review(CurrentActor actor, UUID spaceId, Integer rating, String comment);

    /** Gia sư hủy lớp mình vừa tạo khi học viên chưa xác nhận (PENDING_CONFIRM → CLOSED), để tạo lại lớp khác. */
    ClassroomSummaryResponse withdraw(CurrentActor actor, UUID spaceId);

    /** Đóng các lớp chờ xác nhận đã quá hạn (tác vụ nền). @return số lớp vừa đóng */
    int closeUnconfirmed();

    ClassroomSummaryResponse getDetail(CurrentActor actor, UUID spaceId);

    /** Gia sư của lớp đổi tên lớp (lớp đang hoạt động, gói hội viên còn hiệu lực). */
    ClassroomSummaryResponse rename(CurrentActor actor, UUID spaceId, String title);

    /** Gia sư sửa khóa học: tổng số buổi (không nhỏ hơn số buổi đã học), ngày bắt đầu (khi chưa có buổi nào diễn ra). */
    ClassroomSummaryResponse updateCourse(CurrentActor actor, UUID spaceId, com.kizuna.features.classroom.dto.ClassroomCourseRequest request);

    /**
     * Gia sư đổi hình thức học của lớp. Sang online / đổi link: áp dụng ngay, báo học viên. Sang học trực tiếp / đổi địa điểm:
     * tạo đề nghị chờ học viên đồng ý trong 24 giờ, lớp giữ hình thức cũ (409 nếu đã có đề nghị đang chờ).
     */
    ClassroomSummaryResponse updateDelivery(CurrentActor actor, UUID spaceId, com.kizuna.features.classroom.dto.ClassroomDeliveryRequest request);

    /** Học viên đồng ý đề nghị đổi hình thức học: lớp áp dụng hình thức / địa điểm mới từ buổi tiếp theo, báo gia sư. */
    ClassroomSummaryResponse acceptDeliveryChange(CurrentActor actor, UUID spaceId);

    /** Học viên từ chối đề nghị đổi hình thức học (lý do bắt buộc, tối đa 1000 ký tự): lớp giữ nguyên, gia sư thấy lý do. */
    ClassroomSummaryResponse declineDeliveryChange(CurrentActor actor, UUID spaceId, String reason);

    /** Gia sư rút đề nghị đổi hình thức học đang chờ, báo học viên. */
    ClassroomSummaryResponse withdrawDeliveryChange(CurrentActor actor, UUID spaceId);

    /** Tác vụ nền: đề nghị quá 24 giờ → hết hạn (báo gia sư); lớp không còn hoạt động → hủy. @return số đề nghị vừa đóng */
    int closeStaleDeliveryRequests();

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
