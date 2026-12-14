package com.kizuna.features.classroom.repository;

import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LearningSpaceRepository extends JpaRepository<LearningSpace, UUID> {

    @EntityGraph(attributePaths = {"tutor", "tutor.user", "learner", "learner.user"})
    List<LearningSpace> findByTutor_TutorIdOrderByCreatedAtDesc(UUID tutorId);

    @EntityGraph(attributePaths = {"tutor", "tutor.user", "learner", "learner.user"})
    List<LearningSpace> findByLearner_LearnerIdOrderByCreatedAtDesc(UUID learnerId);

    @EntityGraph(attributePaths = {"tutor", "tutor.user", "learner", "learner.user"})
    Optional<LearningSpace> findWithParticipantsBySpaceId(UUID spaceId);

    /**
     * Khóa dòng lớp học (SELECT ... FOR UPDATE) tới hết transaction, để các thao tác thêm/sửa lịch
     * của cùng một lớp chạy lần lượt (chặn trường hợp bấm "Thêm buổi" 2 lần liên tiếp lọt buổi trùng giờ).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s.spaceId FROM LearningSpace s WHERE s.spaceId = :spaceId")
    Optional<UUID> lockById(@Param("spaceId") UUID spaceId);

    /** Các lớp đang mở (theo danh sách trạng thái truyền vào) mà gia sư (tutorId) HOẶC học viên (learnerId) tham gia; tham số còn lại để null. */
    @Query("""
            SELECT sp FROM LearningSpace sp
            JOIN FETCH sp.tutor t JOIN FETCH t.user
            JOIN FETCH sp.learner l JOIN FETCH l.user
            WHERE sp.status IN :statuses
              AND (t.tutorId = :tutorId OR l.learnerId = :learnerId)
            """)
    List<LearningSpace> findOpenOfParticipants(@Param("tutorId") UUID tutorId,
                                               @Param("learnerId") UUID learnerId,
                                               @Param("statuses") Collection<LearningSpaceStatus> statuses);

    boolean existsByTutor_TutorIdAndLearner_LearnerIdAndStatusIn(UUID tutorId, UUID learnerId,
                                                                 Collection<LearningSpaceStatus> statuses);

    /** Số lớp của học viên (theo user_id) đang ở các trạng thái cho trước; dùng để mở khóa công cụ học. */
    long countByLearner_User_UserIdAndStatusIn(UUID userId, Collection<LearningSpaceStatus> statuses);

    /**
     * Truy vấn CHỈ ĐỌC bảng connection_requests (thuộc tutor_search, không import entity của feature đó):
     * học viên đã được gia sư chấp nhận kết nối và chưa có lớp đang hoạt động / chờ xác nhận với gia sư này.
     */
    @Query(value = """
            SELECT DISTINCT cr.learner_id
            FROM connection_requests cr
            WHERE cr.tutor_id = :tutorId
              AND cr.status = 'ACCEPTED'
              AND NOT EXISTS (
                  SELECT 1 FROM learning_spaces ls
                  WHERE ls.tutor_id = cr.tutor_id
                    AND ls.learner_id = cr.learner_id
                    AND ls.status IN ('ACTIVE', 'PENDING_CONFIRM'))
            """, nativeQuery = true)
    List<UUID> findEligibleLearnerIds(@Param("tutorId") UUID tutorId);

    /** Truy vấn CHỈ ĐỌC: cặp gia sư - học viên có kết nối đã được chấp nhận hay không. */
    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM connection_requests cr
                WHERE cr.tutor_id = :tutorId
                  AND cr.learner_id = :learnerId
                  AND cr.status = 'ACCEPTED')
            """, nativeQuery = true)
    boolean hasAcceptedConnection(@Param("tutorId") UUID tutorId, @Param("learnerId") UUID learnerId);

    /** Học viên không học nữa: hủy kết nối trực tiếp được nhận gần nhất (kết nối của các khóa trước giữ nguyên). */
    @Modifying
    @Query(value = """
            UPDATE connection_requests SET status = 'CANCELLED', responded_at = now(), response_message = :reason
            WHERE request_id = (
                SELECT cr.request_id FROM connection_requests cr
                WHERE cr.tutor_id = :tutorId AND cr.learner_id = :learnerId
                  AND cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
                ORDER BY cr.responded_at DESC NULLS LAST LIMIT 1)
            """, nativeQuery = true)
    int cancelLatestAcceptedConnection(@Param("tutorId") UUID tutorId, @Param("learnerId") UUID learnerId,
                                       @Param("reason") String reason);

    /**
     * Khóa học vừa hoàn thành → kết nối trực tiếp (đã đồng ý trước lúc tạo lớp) chuyển "Đã kết thúc": không tạo lớp mới
     * từ kết nối cũ, học tiếp thì học viên gửi yêu cầu mới. Bỏ qua nếu hai bên còn lớp đang mở. Cùng câu với migration 046.
     */
    @Modifying
    @Query(value = """
            UPDATE connection_requests cr SET status = 'COMPLETED'
            WHERE cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
              AND EXISTS (SELECT 1 FROM learning_spaces ld
                          WHERE ld.space_id IN (:spaceIds) AND ld.status = 'COMPLETED'
                            AND ld.tutor_id = cr.tutor_id AND ld.learner_id = cr.learner_id
                            AND ld.created_at >= COALESCE(cr.responded_at, cr.created_at))
              AND NOT EXISTS (SELECT 1 FROM learning_spaces lo
                              WHERE lo.tutor_id = cr.tutor_id AND lo.learner_id = cr.learner_id
                                AND lo.status IN ('ACTIVE', 'PAUSED', 'PENDING_CONFIRM'))
            """, nativeQuery = true)
    int completeConnectionsOf(@Param("spaceIds") Collection<UUID> spaceIds);

    /**
     * Lưu đánh giá gia sư (migration 044: mỗi học viên 1 đánh giá / gia sư): chưa có thì thêm,
     * có rồi thì ghi đè số sao, nhận xét và lớp (lớp nơi học viên sửa gần nhất).
     */
    @Modifying
    @Query(value = """
            INSERT INTO tutor_reviews (learner_id, tutor_id, space_id, rating, comment)
            VALUES (:learnerId, :tutorId, :spaceId, :rating, :comment)
            ON CONFLICT (learner_id, tutor_id) DO UPDATE
            SET rating = EXCLUDED.rating, comment = EXCLUDED.comment, space_id = EXCLUDED.space_id
            """, nativeQuery = true)
    int upsertReview(@Param("learnerId") UUID learnerId, @Param("tutorId") UUID tutorId, @Param("spaceId") UUID spaceId,
                     @Param("rating") int rating, @Param("comment") String comment);

    /** Tính lại điểm trung bình và số đánh giá của gia sư. */
    @Modifying
    @Query(value = """
            UPDATE tutors SET avg_rating = r.avg_rating, total_reviews = r.total
            FROM (SELECT ROUND(AVG(rating), 2) AS avg_rating, COUNT(*) AS total
                  FROM tutor_reviews WHERE tutor_id = :tutorId) r
            WHERE tutors.tutor_id = :tutorId
            """, nativeQuery = true)
    int refreshTutorRating(@Param("tutorId") UUID tutorId);

    /** Đánh giá của học viên dành cho gia sư, mới nhất trước: [learner_name, avatar_url, course_name, rating, comment, created_at]. */
    @Query(value = """
            SELECT COALESCE(u.full_name, 'Học viên') AS learner_name, u.avatar_url, ls.title,
                   tr.rating, tr.comment, tr.created_at
            FROM tutor_reviews tr
            LEFT JOIN learners l ON l.learner_id = tr.learner_id
            LEFT JOIN users u ON u.user_id = l.user_id
            LEFT JOIN learning_spaces ls ON ls.space_id = tr.space_id
            WHERE tr.tutor_id = :tutorId
            ORDER BY tr.created_at DESC
            """, nativeQuery = true)
    List<Object[]> findReviewsOfTutor(@Param("tutorId") UUID tutorId);

    /** Hình thức học + địa điểm của yêu cầu kết nối khóa học đã nhận gần nhất: [learning_mode, location_details]. */
    @Query(value = """
            SELECT cr.learning_mode, cr.location_details FROM connection_requests cr
            WHERE cr.tutor_id = :tutorId AND cr.learner_id = :learnerId
              AND cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
            ORDER BY cr.responded_at DESC NULLS LAST LIMIT 1
            """, nativeQuery = true)
    List<Object[]> findAcceptedConnectionDelivery(@Param("tutorId") UUID tutorId, @Param("learnerId") UUID learnerId);

    /** Như {@link #findAcceptedConnectionDelivery} cho nhiều học viên trong 1 query: [learner_id, learning_mode, location_details]. */
    @Query(value = """
            SELECT DISTINCT ON (cr.learner_id) cr.learner_id, cr.learning_mode, cr.location_details
            FROM connection_requests cr
            WHERE cr.tutor_id = :tutorId AND cr.learner_id IN (:learnerIds)
              AND cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
            ORDER BY cr.learner_id, cr.responded_at DESC NULLS LAST
            """, nativeQuery = true)
    List<Object[]> findAcceptedConnectionDeliveries(@Param("tutorId") UUID tutorId, @Param("learnerIds") Collection<UUID> learnerIds);

    /**
     * Ca hằng tuần học viên đã chọn trong yêu cầu kết nối được nhận gần nhất của từng học viên:
     * [learner_id, day_of_week, start_time 'HH:MM', end_time 'HH:MM' | null], thứ đã đổi sang quy ước của lớp học
     * (1 = Thứ Hai ... 7 = Chủ nhật; ca kết nối lưu 1 = Chủ nhật ... 7 = Thứ Bảy). end_time = giờ kết thúc theo thời lượng
     * môn (null với yêu cầu cũ). Lớp tạo cho học viên phải theo đúng các ca này.
     */
    @Query(value = """
            SELECT latest.learner_id,
                   CASE WHEN s.day_of_week = 1 THEN 7 ELSE s.day_of_week - 1 END,
                   to_char(s.start_time, 'HH24:MI'),
                   to_char(s.end_time, 'HH24:MI')
            FROM (SELECT DISTINCT ON (cr.learner_id) cr.learner_id, cr.request_id
                  FROM connection_requests cr
                  WHERE cr.tutor_id = :tutorId AND cr.learner_id IN (:learnerIds)
                    AND cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
                  ORDER BY cr.learner_id, cr.responded_at DESC NULLS LAST) latest
            JOIN connection_request_slots s ON s.request_id = latest.request_id
            ORDER BY latest.learner_id, s.day_of_week, s.start_time
            """, nativeQuery = true)
    List<Object[]> findAcceptedConnectionSlots(@Param("tutorId") UUID tutorId, @Param("learnerIds") Collection<UUID> learnerIds);

    /**
     * Truy vấn CHỈ ĐỌC: lần gần nhất gia sư chấp nhận kết nối của từng học viên: [learner_id, thời điểm].
     * Dùng để biết học viên đã báo "không muốn học nữa" có gửi lại yêu cầu kết nối mới sau đó chưa.
     */
    @Query(value = """
            SELECT cr.learner_id, MAX(COALESCE(cr.responded_at, cr.created_at))
            FROM connection_requests cr
            WHERE cr.tutor_id = :tutorId AND cr.learner_id IN (:learnerIds) AND cr.status = 'ACCEPTED'
            GROUP BY cr.learner_id
            """, nativeQuery = true)
    List<Object[]> findLatestAcceptedAt(@Param("tutorId") UUID tutorId, @Param("learnerIds") Collection<UUID> learnerIds);

    /** Lớp ở trạng thái cho trước được tạo trước mốc thời gian (lớp chờ học viên xác nhận đã quá hạn). */
    List<LearningSpace> findByStatusAndCreatedAtBefore(LearningSpaceStatus status, java.time.OffsetDateTime before);

    /** Lớp theo trạng thái có đặt tổng số buổi (ứng viên tự hoàn thành). */
    List<LearningSpace> findByStatusAndTotalSessionsIsNotNull(LearningSpaceStatus status);
}
