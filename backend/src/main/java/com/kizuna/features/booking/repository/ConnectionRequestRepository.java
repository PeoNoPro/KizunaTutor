package com.kizuna.features.booking.repository;

import com.kizuna.features.booking.entity.ConnectionRequest;
import com.kizuna.features.booking.entity.ConnectionRequestStatus;
import com.kizuna.features.booking.entity.ConnectionRequestType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ConnectionRequestRepository extends JpaRepository<ConnectionRequest, UUID> {

    /**
     * Đọc yêu cầu và khóa dòng (SELECT ... FOR UPDATE) tới hết transaction: hai thao tác cùng lúc trên một yêu cầu
     * (gia sư đồng ý / học viên hủy / bấm đúp) phải chờ nhau, lệnh sau đọc được trạng thái mới.
     */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT cr FROM ConnectionRequest cr WHERE cr.requestId = :id")
    Optional<ConnectionRequest> findLockedById(@org.springframework.data.repository.query.Param("id") UUID id);

    /** Yêu cầu kết nối đang chờ đã quá hạn của một cặp học viên–gia sư (khóa dòng để tự hết hạn). */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT cr FROM ConnectionRequest cr "
            + "WHERE cr.learner.learnerId = :learnerId AND cr.tutor.tutorId = :tutorId "
            + "AND cr.requestType = com.kizuna.features.booking.entity.ConnectionRequestType.DIRECT "
            // status truyền bằng tham số: hằng enum trong JPQL bị Hibernate ép kiểu '::ConnectionRequestStatus' (kiểu không tồn tại trong DB)
            + "AND cr.status = :status "
            + "AND cr.createdAt < :before")
    java.util.List<ConnectionRequest> findStaleDirectOfPairLocked(
            @org.springframework.data.repository.query.Param("learnerId") UUID learnerId,
            @org.springframework.data.repository.query.Param("tutorId") UUID tutorId,
            @org.springframework.data.repository.query.Param("status") ConnectionRequestStatus status,
            @org.springframework.data.repository.query.Param("before") java.time.OffsetDateTime before);

    Page<ConnectionRequest> findByLearnerLearnerId(UUID learnerId, Pageable pageable);

    Page<ConnectionRequest> findByTutorTutorId(UUID tutorId, Pageable pageable);

    /**
     * Trạng thái của học viên với MỌI gia sư trong 1 query (danh sách gia sư): [tutor_id, mức] với mức
     * 1 = đang học (như existsActiveDirectConnection), 2 = yêu cầu kết nối đang chờ, 3 = buổi học thử đang mở
     * (PENDING / CONFIRMED / RESCHEDULED = BookingLimits.OPEN_TRIAL_STATUSES), 4 = đã học thử xong (COMPLETED). Lấy mức nhỏ nhất, như relationStatus.
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT x.tutor_id, MIN(x.p) FROM (
                SELECT ls.tutor_id, 1 AS p FROM learning_spaces ls
                WHERE ls.learner_id = :learnerId AND ls.status IN ('ACTIVE', 'PAUSED', 'PENDING_CONFIRM')
                UNION ALL
                SELECT cr.tutor_id, 1 FROM connection_requests cr
                WHERE cr.learner_id = :learnerId AND cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
                  AND (NOT EXISTS (SELECT 1 FROM learning_spaces ls
                                   WHERE ls.learner_id = cr.learner_id AND ls.tutor_id = cr.tutor_id
                                     AND ls.created_at >= COALESCE(cr.responded_at, cr.created_at))
                       OR EXISTS (SELECT 1 FROM connection_request_sessions s
                                  WHERE s.request_id = cr.request_id
                                    AND (s.session_date + s.end_time) > (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')))
                UNION ALL
                SELECT cr.tutor_id, 2 FROM connection_requests cr
                WHERE cr.learner_id = :learnerId AND cr.request_type = 'DIRECT' AND cr.status = 'PENDING'
                UNION ALL
                SELECT tb.tutor_id, 3 FROM trial_bookings tb
                WHERE tb.learner_id = :learnerId AND tb.booking_status IN ('PENDING', 'CONFIRMED', 'RESCHEDULED')
                UNION ALL
                SELECT tb.tutor_id, 4 FROM trial_bookings tb
                WHERE tb.learner_id = :learnerId AND tb.booking_status = 'COMPLETED'
            ) x GROUP BY x.tutor_id
            """, nativeQuery = true)
    java.util.List<Object[]> findRelationsOfLearner(@org.springframework.data.repository.query.Param("learnerId") UUID learnerId);

    /**
     * Học viên và gia sư ĐANG học với nhau (không cho gửi thêm yêu cầu kết nối), khi có một trong:
     *  - lớp học đang mở (ACTIVE / PAUSED) giữa hai người;
     *  - kết nối trực tiếp đã được nhận mà gia sư chưa tạo lớp (không có lớp nào tạo từ lúc nhận trở đi);
     *  - kết nối kiểu cũ (buổi theo ngày) còn buổi chưa kết thúc.
     * Lớp đã kết thúc (COMPLETED) thì được đăng ký học tiếp. Yêu cầu học thử (TRIAL) không tính.
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM learning_spaces ls
                WHERE ls.learner_id = :learnerId AND ls.tutor_id = :tutorId AND ls.status IN ('ACTIVE', 'PAUSED', 'PENDING_CONFIRM'))
            OR EXISTS (
                SELECT 1 FROM connection_requests cr
                WHERE cr.learner_id = :learnerId AND cr.tutor_id = :tutorId
                  AND cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
                  AND (
                      NOT EXISTS (SELECT 1 FROM learning_spaces ls
                                  WHERE ls.learner_id = cr.learner_id AND ls.tutor_id = cr.tutor_id
                                    AND ls.created_at >= COALESCE(cr.responded_at, cr.created_at))
                      OR EXISTS (SELECT 1 FROM connection_request_sessions s
                                 WHERE s.request_id = cr.request_id
                                   AND (s.session_date + s.end_time) > (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh'))))
            """, nativeQuery = true)
    boolean existsActiveDirectConnection(@org.springframework.data.repository.query.Param("learnerId") UUID learnerId,
                                         @org.springframework.data.repository.query.Param("tutorId") UUID tutorId);

    /** Học viên đã xác nhận một lớp với gia sư (đang học hoặc đã học xong). */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT EXISTS (SELECT 1 FROM learning_spaces ls
                           WHERE ls.learner_id = :learnerId AND ls.tutor_id = :tutorId
                             AND ls.status IN ('ACTIVE', 'PAUSED', 'COMPLETED'))
            """, nativeQuery = true)
    boolean hasStudiedWith(@org.springframework.data.repository.query.Param("learnerId") UUID learnerId,
                           @org.springframework.data.repository.query.Param("tutorId") UUID tutorId);

    /** Yêu cầu loại / trạng thái cho trước được phản hồi trước mốc thời gian (vd. đề nghị đổi giờ quá hạn). Khóa dòng. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.List<ConnectionRequest> findByRequestTypeAndStatusAndRespondedAtBefore(ConnectionRequestType requestType,
                                                                                    ConnectionRequestStatus status,
                                                                                    java.time.OffsetDateTime before);

    /** Yêu cầu của một cặp học viên - gia sư theo loại và trạng thái. */
    java.util.List<ConnectionRequest> findByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(UUID learnerId, UUID tutorId,
                                                                                                  ConnectionRequestType requestType,
                                                                                                  ConnectionRequestStatus status);

    /** Cặp học viên - gia sư có (hoặc từng có) yêu cầu kết nối ở trạng thái cho trước, mọi loại yêu cầu. */
    boolean existsByLearnerLearnerIdAndTutorTutorIdAndStatus(UUID learnerId, UUID tutorId, ConnectionRequestStatus status);

    boolean existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(UUID learnerId, UUID tutorId,
                                                                          ConnectionRequestType requestType,
                                                                          ConnectionRequestStatus status);

    /** Gia sư đã từ chối yêu cầu loại này của học viên sau mốc thời gian cho trước hay chưa. */
    boolean existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatusAndRespondedAtAfter(
            UUID learnerId, UUID tutorId, ConnectionRequestType requestType,
            ConnectionRequestStatus status, java.time.OffsetDateTime after);

    /** Yêu cầu loại này đang ở trạng thái cho trước và được tạo trước mốc thời gian (dùng để tự hết hạn). */
    /** Yêu cầu loại này của một học viên theo trạng thái (dùng để tự hủy yêu cầu đang chờ bị trùng khi học viên đã kết nối). */
    java.util.List<ConnectionRequest> findByLearnerLearnerIdAndRequestTypeAndStatus(
            UUID learnerId, ConnectionRequestType requestType, ConnectionRequestStatus status);

    /**
     * Gia sư có buổi học kết nối SẮP TỚI trong ca hằng tuần này không (yêu cầu đã đồng ý).
     * dayOfWeek: 1 = Chủ nhật ... 7 = Thứ Bảy (giờ Việt Nam). Dùng để chặn xóa / tắt ca rảnh đang có học viên.
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM connection_request_sessions s
                JOIN connection_requests cr ON cr.request_id = s.request_id
                WHERE cr.tutor_id = :tutorId AND cr.request_type = 'DIRECT'
                  AND cr.status = 'ACCEPTED'
                  AND (s.session_date + s.start_time) > (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')
                  AND (EXTRACT(DOW FROM s.session_date) + 1) = :dayOfWeek
                  AND s.start_time < :endTime AND s.end_time > :startTime)
            """, nativeQuery = true)
    boolean existsUpcomingSessionInWeeklySlot(@org.springframework.data.repository.query.Param("tutorId") UUID tutorId,
                                              @org.springframework.data.repository.query.Param("dayOfWeek") int dayOfWeek,
                                              @org.springframework.data.repository.query.Param("startTime") java.time.LocalTime startTime,
                                              @org.springframework.data.repository.query.Param("endTime") java.time.LocalTime endTime);

    /**
     * Yêu cầu kết nối trực tiếp đang chờ mà đã có buổi học bắt đầu (giờ Việt Nam).
     * Khóa dòng (tác vụ tự hết hạn): yêu cầu vừa được gia sư/học viên xử lý xong thì không còn khớp và bị bỏ qua.
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT cr.* FROM connection_requests cr
            WHERE cr.request_type = 'DIRECT' AND cr.status = 'PENDING'
              AND EXISTS (SELECT 1 FROM connection_request_sessions s
                          WHERE s.request_id = cr.request_id
                            AND (s.session_date + s.start_time) <= (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh'))
            FOR UPDATE OF cr
            """, nativeQuery = true)
    java.util.List<ConnectionRequest> findPendingDirectWithStartedSession();

    /**
     * Kết nối trực tiếp (ca hằng tuần) gia sư đồng ý trước mốc {@code before} mà chưa có lớp học nào tạo sau lúc đồng ý:
     * gia sư không tạo lớp kịp hạn → tự hủy, nhả ca (cùng điều kiện "lớp tạo sau lúc đồng ý" với ConnectionBusyLoader.ACCEPTED_SLOT_HELD).
     * Khóa dòng (tác vụ tự hết hạn), như findPendingDirectWithStartedSession.
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT cr.* FROM connection_requests cr
            WHERE cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
              AND COALESCE(cr.responded_at, cr.created_at) < :before
              AND NOT EXISTS (SELECT 1 FROM connection_request_sessions x WHERE x.request_id = cr.request_id)
              AND NOT EXISTS (SELECT 1 FROM learning_spaces ls
                              WHERE ls.tutor_id = cr.tutor_id AND ls.learner_id = cr.learner_id
                                AND ls.created_at >= COALESCE(cr.responded_at, cr.created_at))
            FOR UPDATE OF cr
            """, nativeQuery = true)
    java.util.List<ConnectionRequest> findAcceptedDirectWithoutClassBefore(
            @org.springframework.data.repository.query.Param("before") java.time.OffsetDateTime before);

    /** Khóa dòng (tác vụ tự hết hạn), như findPendingDirectWithStartedSession. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.List<ConnectionRequest> findByRequestTypeAndStatusAndCreatedAtBefore(
            ConnectionRequestType requestType, ConnectionRequestStatus status, java.time.OffsetDateTime before);

    @EntityGraph(attributePaths = {"learner", "learner.user", "tutor", "tutor.user"})
    Page<ConnectionRequest> findByLearnerLearnerIdAndRequestType(UUID learnerId, ConnectionRequestType requestType, Pageable pageable);

    @EntityGraph(attributePaths = {"learner", "learner.user", "tutor", "tutor.user"})
    Page<ConnectionRequest> findByLearnerLearnerIdAndRequestTypeAndStatus(UUID learnerId, ConnectionRequestType requestType,
                                                                         ConnectionRequestStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"learner", "learner.user", "tutor", "tutor.user"})
    Page<ConnectionRequest> findByTutorTutorIdAndRequestType(UUID tutorId, ConnectionRequestType requestType, Pageable pageable);

    @EntityGraph(attributePaths = {"learner", "learner.user", "tutor", "tutor.user"})
    Page<ConnectionRequest> findByTutorTutorIdAndRequestTypeAndStatus(UUID tutorId, ConnectionRequestType requestType,
                                                                     ConnectionRequestStatus status, Pageable pageable);

    /**
     * Mỗi cặp học viên - gia sư chỉ có MỘT kết nối đang hiệu lực: kết nối "Đã kết nối" cũ (lớp của nó đã đóng / kết thúc)
     * chuyển "Đã kết thúc" khi học viên gửi yêu cầu mới hoặc gia sư đồng ý yêu cầu mới. Không vậy thì kết nối cũ treo mãi
     * và gia sư vẫn tạo lớp được dù vừa từ chối yêu cầu mới. keepRequestId = yêu cầu mới (không đụng tới). Cùng điều kiện migration 047.
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = """
            UPDATE connection_requests SET status = 'COMPLETED'
            WHERE learner_id = :learnerId AND tutor_id = :tutorId
              AND request_type = 'DIRECT' AND status = 'ACCEPTED' AND request_id <> :keepRequestId
            """, nativeQuery = true)
    int completeOtherAcceptedOfPair(@org.springframework.data.repository.query.Param("learnerId") UUID learnerId,
                                    @org.springframework.data.repository.query.Param("tutorId") UUID tutorId,
                                    @org.springframework.data.repository.query.Param("keepRequestId") UUID keepRequestId);

}
