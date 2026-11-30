package com.kizuna.features.booking.repository;

import com.kizuna.features.booking.entity.ConnectionRequestSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalTime;
import java.util.UUID;

@Repository
public interface ConnectionRequestSlotRepository extends JpaRepository<ConnectionRequestSlot, UUID> {

    /**
     * Ca hằng tuần của gia sư đã bị "khóa" bởi một kết nối trực tiếp đã được đồng ý (trừ yêu cầu excludeRequestId).
     * Ca được nhả khi lớp tạo SAU lúc đồng ý kết nối này đã kết thúc (COMPLETED/CLOSED) và cặp không còn lớp đang mở.
     * Lớp cũ đã đóng từ trước (kết nối trước đó của cùng cặp) không nhả kết nối mới
     * (cùng quy tắc với ConnectionRequestRepository.existsActiveDirectConnection).
     * Truy vấn CHỈ ĐỌC learning_spaces (FE-06). dayOfWeek: 1 = Chủ nhật ... 7 = Thứ Bảy.
     */
    @Query(value = """
            SELECT EXISTS (
                SELECT 1
                FROM connection_request_slots s
                JOIN connection_requests cr ON cr.request_id = s.request_id
                WHERE cr.tutor_id = :tutorId
                  AND cr.request_type = 'DIRECT'
                  AND cr.status = 'ACCEPTED'
                  AND cr.request_id <> :excludeRequestId
                  AND s.day_of_week = :dayOfWeek
                  AND s.start_time < :endTime
                  -- Ca chưa có giờ kết thúc (độ dài chốt khi tạo lớp FE-06) tính 30 phút đầu, như phía Java.
                  -- shortcut: ca bắt đầu 23:30 cộng 30 phút thành 00:00 nên không chặn; nâng cấp nếu cho đặt ca sát nửa đêm.
                  AND COALESCE(s.end_time, s.start_time + INTERVAL '30 minutes') > :startTime
                  AND (
                      EXISTS (SELECT 1 FROM learning_spaces ls
                              WHERE ls.tutor_id = cr.tutor_id AND ls.learner_id = cr.learner_id
                                AND ls.status IN ('ACTIVE', 'PAUSED', 'PENDING_CONFIRM'))
                      OR NOT EXISTS (SELECT 1 FROM learning_spaces ls
                                     WHERE ls.tutor_id = cr.tutor_id AND ls.learner_id = cr.learner_id
                                       AND ls.created_at >= COALESCE(cr.responded_at, cr.created_at))
                  ))
            """, nativeQuery = true)
    boolean existsLockedSlotOverlap(@Param("tutorId") UUID tutorId,
                                    @Param("excludeRequestId") UUID excludeRequestId,
                                    @Param("dayOfWeek") int dayOfWeek,
                                    @Param("startTime") LocalTime startTime,
                                    @Param("endTime") LocalTime endTime);

    /**
     * Lịch của HỌC VIÊN: ca hằng tuần học viên đã được một gia sư KHÁC đồng ý mà CHƯA mở lớp (giữ chỗ ngay từ lúc
     * gia sư bấm đồng ý), có đè lên khoảng giờ này không. Khi đã mở lớp, lịch lớp thay thế ca này (kiểm tra riêng).
     * Lớp tạo sau lúc đồng ý mà đã đóng / học xong thì ca được nhả. dayOfWeek: 1 = Chủ nhật ... 7 = Thứ Bảy.
     */
    @Query(value = """
            SELECT EXISTS (
                SELECT 1
                FROM connection_request_slots s
                JOIN connection_requests cr ON cr.request_id = s.request_id
                WHERE cr.learner_id = :learnerId
                  AND cr.tutor_id <> :excludeTutorId
                  AND cr.request_type = 'DIRECT'
                  AND cr.status = 'ACCEPTED'
                  AND cr.request_id <> :excludeRequestId
                  AND s.day_of_week = :dayOfWeek
                  AND s.start_time < :endTime
                  AND COALESCE(s.end_time, s.start_time + INTERVAL '30 minutes') > :startTime
                  AND NOT EXISTS (SELECT 1 FROM learning_spaces ls
                                  WHERE ls.tutor_id = cr.tutor_id AND ls.learner_id = cr.learner_id
                                    AND ls.created_at >= COALESCE(cr.responded_at, cr.created_at)))
            """, nativeQuery = true)
    boolean existsLearnerHeldSlotOverlap(@Param("learnerId") UUID learnerId,
                                         @Param("excludeTutorId") UUID excludeTutorId,
                                         @Param("excludeRequestId") UUID excludeRequestId,
                                         @Param("dayOfWeek") int dayOfWeek,
                                         @Param("startTime") LocalTime startTime,
                                         @Param("endTime") LocalTime endTime);
}
