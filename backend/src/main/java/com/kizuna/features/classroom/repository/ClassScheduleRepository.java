package com.kizuna.features.classroom.repository;

import com.kizuna.features.classroom.entity.ClassSchedule;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ClassScheduleRepository extends JpaRepository<ClassSchedule, UUID> {

    /** Các buổi hằng tuần ĐANG hiệu lực của lớp. */
    @Query("""
            SELECT s FROM ClassSchedule s
            WHERE s.space.spaceId = :spaceId AND s.activeUntil IS NULL
            ORDER BY s.dayOfWeek, s.startTime
            """)
    List<ClassSchedule> findBySpace_SpaceIdOrderByDayOfWeekAscStartTimeAsc(@Param("spaceId") UUID spaceId);

    /** Mọi buổi hằng tuần của các lớp (kể cả đã hết hiệu lực) — dùng để sinh lịch buổi học của khóa. */
    List<ClassSchedule> findBySpace_SpaceIdIn(Collection<UUID> spaceIds);

    /** Buổi hằng tuần ĐANG hiệu lực của lớp. */
    @Query("SELECT s FROM ClassSchedule s WHERE s.scheduleId = :scheduleId AND s.space.spaceId = :spaceId AND s.activeUntil IS NULL")
    Optional<ClassSchedule> findByScheduleIdAndSpace_SpaceId(@Param("scheduleId") UUID scheduleId, @Param("spaceId") UUID spaceId);

    /**
     * Buổi hằng tuần của lớp còn sinh buổi học từ :now trở đi: đang hiệu lực, hoặc lịch cũ vừa đổi nhưng còn chạy đến
     * hết tuần có buổi dời / hủy riêng cuối cùng (activeUntil ở tương lai). Dùng khi dời / hủy / khôi phục MỘT buổi.
     */
    @Query("""
            SELECT s FROM ClassSchedule s
            WHERE s.scheduleId = :scheduleId AND s.space.spaceId = :spaceId
              AND (s.activeUntil IS NULL OR s.activeUntil > :now)
            """)
    Optional<ClassSchedule> findRunningSchedule(@Param("scheduleId") UUID scheduleId, @Param("spaceId") UUID spaceId,
                                                @Param("now") java.time.OffsetDateTime now);

    /** Số buổi hằng tuần ĐANG hiệu lực của lớp. */
    @Query("SELECT COUNT(s) FROM ClassSchedule s WHERE s.space.spaceId = :spaceId AND s.activeUntil IS NULL")
    long countBySpace_SpaceId(@Param("spaceId") UUID spaceId);

    /** Thời khóa biểu: lịch các lớp đang mở của gia sư (tutorId) hoặc học viên (learnerId); tham số còn lại để null. */
    @Query("""
            SELECT s FROM ClassSchedule s
            JOIN FETCH s.space sp
            JOIN FETCH sp.tutor t JOIN FETCH t.user
            JOIN FETCH sp.learner l JOIN FETCH l.user
            WHERE sp.status IN :statuses
              AND s.activeUntil IS NULL
              AND (t.tutorId = :tutorId OR l.learnerId = :learnerId)
            ORDER BY s.dayOfWeek, s.startTime
            """)
    List<ClassSchedule> findTimetable(@Param("tutorId") UUID tutorId,
                                      @Param("learnerId") UUID learnerId,
                                      @Param("statuses") Collection<LearningSpaceStatus> statuses);

    /**
     * Truy vấn CHỈ ĐỌC bảng trial_bookings (thuộc FE-05, không import entity của feature đó):
     * các buổi học thử đã xác nhận / đã dời, chưa kết thúc, của gia sư HOẶC học viên.
     * Mỗi dòng: [0] tutor_id, [1] thứ ISO (1 = Thứ Hai), [2] giờ bắt đầu "HH:mm", [3] giờ kết thúc "HH:mm",
     * [4] ngày "dd/MM/yyyy" — đã quy đổi sang giờ Việt Nam.
     */
    @Query(value = """
            SELECT CAST(tb.tutor_id AS VARCHAR),
                   CAST(EXTRACT(ISODOW FROM tb.scheduled_start_time AT TIME ZONE 'Asia/Ho_Chi_Minh') AS INTEGER),
                   to_char(tb.scheduled_start_time AT TIME ZONE 'Asia/Ho_Chi_Minh', 'HH24:MI'),
                   to_char(tb.scheduled_end_time AT TIME ZONE 'Asia/Ho_Chi_Minh', 'HH24:MI'),
                   to_char(tb.scheduled_start_time AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY')
            FROM trial_bookings tb
            WHERE tb.booking_status IN ('CONFIRMED', 'RESCHEDULED')
              AND tb.scheduled_end_time > CURRENT_TIMESTAMP
              AND (tb.tutor_id = :tutorId OR tb.learner_id = :learnerId)
            """, nativeQuery = true)
    List<Object[]> findUpcomingTrialSlots(@Param("tutorId") UUID tutorId, @Param("learnerId") UUID learnerId);

    /**
     * Truy vấn CHỈ ĐỌC bảng connection_requests / connection_request_slots (thuộc booking, không import entity):
     * ca hằng tuần của kết nối đã được gia sư đồng ý nhưng CHƯA có lớp nào tạo sau lúc đồng ý, và còn trong hạn tạo lớp
     * (đồng ý sau :since). Kết nối quá hạn tạo lớp, hoặc đã có lớp (kể cả lớp học viên từ chối vì không muốn học nữa)
     * thì không còn giữ ca. Lấy của gia sư (với học viên khác) và của học viên (với gia sư khác), bỏ qua chính cặp này.
     * [tutor_id, thứ (1 = Thứ Hai ... 7 = Chủ nhật), giờ bắt đầu 'HH:MM', giờ kết thúc 'HH:MM' | null].
     */
    @Query(value = """
            SELECT cr.tutor_id,
                   CASE WHEN s.day_of_week = 1 THEN 7 ELSE s.day_of_week - 1 END,
                   to_char(s.start_time, 'HH24:MI'),
                   to_char(s.end_time, 'HH24:MI')
            FROM connection_requests cr
            JOIN connection_request_slots s ON s.request_id = cr.request_id
            WHERE cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
              AND (cr.tutor_id = :tutorId OR cr.learner_id = :learnerId)
              AND NOT (cr.tutor_id = :tutorId AND cr.learner_id = :learnerId)
              AND COALESCE(cr.responded_at, cr.created_at) > :since
              AND NOT EXISTS (SELECT 1 FROM learning_spaces x
                              WHERE x.tutor_id = cr.tutor_id AND x.learner_id = cr.learner_id
                                AND x.created_at >= COALESCE(cr.responded_at, cr.created_at))
            """, nativeQuery = true)
    List<Object[]> findHeldConnectionSlots(@Param("tutorId") UUID tutorId, @Param("learnerId") UUID learnerId,
                                           @Param("since") java.time.OffsetDateTime since);

    /** Lịch của các lớp đang mở mà gia sư HOẶC học viên này tham gia — dùng để kiểm tra trùng giờ. */
    @Query("""
            SELECT s FROM ClassSchedule s JOIN FETCH s.space sp
            WHERE sp.status IN :statuses
              AND s.activeUntil IS NULL
              AND (sp.tutor.tutorId = :tutorId OR sp.learner.learnerId = :learnerId)
            """)
    List<ClassSchedule> findOpenSchedulesOfParticipants(@Param("tutorId") UUID tutorId,
                                                        @Param("learnerId") UUID learnerId,
                                                        @Param("statuses") Collection<LearningSpaceStatus> statuses);
}
