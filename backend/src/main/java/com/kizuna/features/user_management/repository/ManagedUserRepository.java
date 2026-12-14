package com.kizuna.features.user_management.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * FE-14: đọc tài khoản gia sư / học viên trên các bảng lõi (users, roles, tutors, learners), đổi đúng cột
 * users.account_status và ghi nhật ký vào system_audit_logs. Không tạo bảng, không sửa cột nào khác.
 * Lần đăng nhập gần nhất đọc từ user_login_activity (migration 037, ghi bởi LoginActivityRecorder).
 */
// Tên bean riêng (trước đây phân hệ admin FE-11 có class cùng tên; đã gỡ 2026-11-23, giữ tên bean để không đổi cấu hình)
@Repository("userManagementRepository")
@RequiredArgsConstructor
public class ManagedUserRepository {

    public static final String AUDIT_ACTION = "USER_ACCOUNT_STATUS_CHANGE";

    private final JdbcTemplate jdbc;

    public record Account(UUID userId, String fullName, String email, String phone, String avatarUrl,
                          String roleName, String status, OffsetDateTime createdAt, OffsetDateTime updatedAt,
                          OffsetDateTime lastLoginAt) {
    }

    public record AccountRow(UUID userId, String fullName, String email, String roleName, String status,
                             OffsetDateTime createdAt, OffsetDateTime lastLoginAt) {
    }

    public record TutorRow(Long tutorCode, String headline, Integer experienceYears, String highestJlptLevel,
                           BigDecimal avgRating, Integer totalReviews, String tutorState, String phone,
                           LocalDate dateOfBirth, String address, OffsetDateTime verifiedAt) {
    }

    public record LearnerRow(String currentLevel, String targetLevel, String learningGoals, String province,
                             String address) {
    }

    public record AuditRow(OffsetDateTime changedAt, String actorName, String fromStatus, String toStatus,
                           String reason, String messageToUser) {
    }

    public record Page(List<AccountRow> items, long total) {
    }

    private static final String ACCOUNT_FROM = " FROM users u JOIN roles r ON r.role_id = u.role_id WHERE u.deleted_at IS NULL";

    /** Danh sách theo vai trò, lọc trạng thái và từ khóa (họ tên, email), mới đăng ký trước. keyword đã được thoát ký tự LIKE. */
    public Page list(String roleName, String status, String likePattern, int page, int size) {
        StringBuilder where = new StringBuilder(ACCOUNT_FROM).append(" AND r.role_name = ?");
        List<Object> args = new ArrayList<>(List.of(roleName));
        if (status != null) {
            where.append(" AND u.account_status::text = ?");
            args.add(status);
        }
        if (likePattern != null) {
            where.append(" AND (u.full_name ILIKE ? ESCAPE '\\' OR u.email ILIKE ? ESCAPE '\\')");
            args.add(likePattern);
            args.add(likePattern);
        }
        Long total = jdbc.queryForObject("SELECT count(*)" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<AccountRow> items = jdbc.query(
                "SELECT u.user_id, u.full_name, u.email, r.role_name, u.account_status::text, u.created_at, "
                        + "(SELECT la.last_login_at FROM user_login_activity la WHERE la.user_id = u.user_id)" + where
                        + " ORDER BY u.created_at DESC, u.user_id LIMIT ? OFFSET ?",
                (rs, i) -> new AccountRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getObject(6, OffsetDateTime.class),
                        rs.getObject(7, OffsetDateTime.class)),
                pageArgs.toArray());
        return new Page(items, total == null ? 0 : total);
    }

    public Optional<Account> findAccount(UUID userId) {
        return jdbc.query("SELECT u.user_id, u.full_name, u.email, u.phone, u.avatar_url, r.role_name, "
                        + "u.account_status::text, u.created_at, u.updated_at, "
                        + "(SELECT la.last_login_at FROM user_login_activity la WHERE la.user_id = u.user_id)" + ACCOUNT_FROM + " AND u.user_id = ?",
                (rs, i) -> new Account(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getObject(8, OffsetDateTime.class),
                        rs.getObject(9, OffsetDateTime.class), rs.getObject(10, OffsetDateTime.class)),
                userId).stream().findFirst();
    }

    public Optional<TutorRow> tutorProfile(UUID userId) {
        return jdbc.query("SELECT tutor_code, headline, experience_years, highest_jlpt_level, avg_rating, total_reviews, "
                        + "tutor_state, phone, date_of_birth, address, verified_at FROM tutors WHERE user_id = ?",
                (rs, i) -> new TutorRow(longOrNull(rs, 1), rs.getString(2), intOrNull(rs, 3), rs.getString(4),
                        rs.getBigDecimal(5), intOrNull(rs, 6), rs.getString(7), rs.getString(8),
                        rs.getObject(9, LocalDate.class), rs.getString(10), rs.getObject(11, OffsetDateTime.class)),
                userId).stream().findFirst();
    }

    public Optional<LearnerRow> learnerProfile(UUID userId) {
        return jdbc.query("SELECT current_level, target_level, learning_goals, province, address FROM learners WHERE user_id = ?",
                (rs, i) -> new LearnerRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)),
                userId).stream().findFirst();
    }

    public List<AuditRow> statusHistory(UUID userId, int limit) {
        return jdbc.query("SELECT l.created_at, a.full_name, l.details->>'fromStatus', l.details->>'toStatus', "
                        + "l.details->>'reason', l.details->>'messageToUser' FROM system_audit_logs l "
                        + "LEFT JOIN users a ON a.user_id = l.actor_user_id "
                        + "WHERE l.action_type = ? AND l.target_id = ? ORDER BY l.created_at DESC, l.log_id LIMIT ?",
                (rs, i) -> new AuditRow(rs.getObject(1, OffsetDateTime.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6)),
                AUDIT_ACTION, userId, limit);
    }

    /** Đổi trạng thái nếu trạng thái hiện tại vẫn là expectedStatus. Trả số dòng đã đổi (0 = đã bị người khác đổi). */
    public int updateStatus(UUID userId, String expectedStatus, String newStatus) {
        return jdbc.update("UPDATE users SET account_status = ?::user_account_status_enum "
                        + "WHERE user_id = ? AND account_status = ?::user_account_status_enum AND deleted_at IS NULL",
                newStatus, userId, expectedStatus);
    }

    public void insertAudit(UUID actorId, UUID targetUserId, String detailsJson) {
        jdbc.update("INSERT INTO system_audit_logs (actor_user_id, action_type, target_entity, target_id, details) "
                + "VALUES (?, ?, 'users', ?, ?::jsonb)", actorId, AUDIT_ACTION, targetUserId, detailsJson);
    }

    // ===== Hệ quả khi khóa / mở lại gia sư (TutorLockEffects) =====

    /** Buổi học thử chưa diễn ra của gia sư còn chờ xác nhận hoặc đã hẹn. */
    public record OpenTrial(UUID bookingId, String status, UUID requestId, OffsetDateTime startTime, UUID learnerUserId) {
    }

    /** Yêu cầu kết nối trực tiếp đang chờ gia sư trả lời. */
    public record PendingRequest(UUID requestId, UUID learnerUserId) {
    }

    /** Lớp đang học hoặc chờ học viên xác nhận. */
    public record OpenClass(UUID spaceId, String title, UUID learnerUserId) {
    }

    /** Khóa dòng tới hết transaction để không đua với thao tác xác nhận / hủy của học viên, gia sư. */
    public List<OpenTrial> openTrialsOfTutor(UUID tutorUserId) {
        return jdbc.query("SELECT tb.booking_id, tb.booking_status::text, tb.request_id, tb.scheduled_start_time, l.user_id "
                        + "FROM trial_bookings tb JOIN tutors t ON t.tutor_id = tb.tutor_id "
                        + "JOIN learners l ON l.learner_id = tb.learner_id "
                        + "WHERE t.user_id = ? AND tb.booking_status::text IN ('PENDING', 'CONFIRMED', 'RESCHEDULED') "
                        + "AND tb.scheduled_start_time > now() ORDER BY tb.scheduled_start_time FOR UPDATE OF tb",
                (rs, i) -> new OpenTrial(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
                        rs.getObject(4, OffsetDateTime.class), rs.getObject(5, UUID.class)),
                tutorUserId);
    }

    /** Hủy buổi học thử (nếu vẫn ở trạng thái cũ), ghi lịch sử và hủy yêu cầu kết nối đi kèm. Trả true nếu đã hủy. */
    public boolean cancelTrial(OpenTrial trial, UUID actorId, String reason) {
        int changed = jdbc.update("UPDATE trial_bookings SET booking_status = 'CANCELLED'::trial_booking_status_enum "
                + "WHERE booking_id = ? AND booking_status::text = ?", trial.bookingId(), trial.status());
        if (changed != 1) return false;
        jdbc.update("INSERT INTO trial_booking_histories (booking_id, changed_by_user_id, previous_status, new_status, change_reason) "
                        + "VALUES (?, ?, ?::trial_booking_status_enum, 'CANCELLED'::trial_booking_status_enum, ?)",
                trial.bookingId(), actorId, trial.status(), reason);
        if (trial.requestId() != null) {
            cancelPendingRequest(trial.requestId());
        }
        return true;
    }

    public List<PendingRequest> pendingRequestsOfTutor(UUID tutorUserId) {
        return jdbc.query("SELECT cr.request_id, l.user_id FROM connection_requests cr "
                        + "JOIN tutors t ON t.tutor_id = cr.tutor_id JOIN learners l ON l.learner_id = cr.learner_id "
                        + "WHERE t.user_id = ? AND cr.status::text = 'PENDING' ORDER BY cr.created_at FOR UPDATE OF cr",
                (rs, i) -> new PendingRequest(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)),
                tutorUserId);
    }

    /** Trả true nếu yêu cầu còn chờ và đã chuyển sang Đã hủy. */
    public boolean cancelPendingRequest(UUID requestId) {
        return jdbc.update("UPDATE connection_requests SET status = 'CANCELLED'::connection_request_status_enum, responded_at = now() "
                + "WHERE request_id = ? AND status::text = 'PENDING'", requestId) == 1;
    }

    /** Chỉ đọc: trạng thái lớp giữ nguyên (nghiệp vụ lớp học không có trạng thái tạm dừng). */
    public List<OpenClass> openClassesOfTutor(UUID tutorUserId) {
        return jdbc.query("SELECT ls.space_id, ls.title, l.user_id FROM learning_spaces ls "
                        + "JOIN tutors t ON t.tutor_id = ls.tutor_id JOIN learners l ON l.learner_id = ls.learner_id "
                        + "WHERE t.user_id = ? AND ls.status::text IN ('ACTIVE', 'PENDING_CONFIRM') ORDER BY ls.title",
                (rs, i) -> new OpenClass(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class)),
                tutorUserId);
    }

    // ===== Hệ quả khi khóa / mở lại học viên (LearnerLockEffects): người cần báo là gia sư =====

    /** Buổi học thử chưa diễn ra của học viên; tutorUserId là gia sư cần báo. */
    public record LearnerTrial(UUID bookingId, String status, UUID requestId, OffsetDateTime startTime, UUID tutorUserId) {
        public OpenTrial asOpenTrial() { return new OpenTrial(bookingId, status, requestId, startTime, null); }
    }

    /** Yêu cầu kết nối trực tiếp học viên gửi, gia sư chưa trả lời. */
    public record LearnerRequest(UUID requestId, UUID tutorUserId) {
    }

    /** Lớp đang học hoặc chờ xác nhận của học viên. */
    public record LearnerClass(UUID spaceId, String title, UUID tutorUserId) {
    }

    public List<LearnerTrial> openTrialsOfLearner(UUID learnerUserId) {
        return jdbc.query("SELECT tb.booking_id, tb.booking_status::text, tb.request_id, tb.scheduled_start_time, t.user_id "
                        + "FROM trial_bookings tb JOIN tutors t ON t.tutor_id = tb.tutor_id "
                        + "JOIN learners l ON l.learner_id = tb.learner_id "
                        + "WHERE l.user_id = ? AND tb.booking_status::text IN ('PENDING', 'CONFIRMED', 'RESCHEDULED') "
                        + "AND tb.scheduled_start_time > now() ORDER BY tb.scheduled_start_time FOR UPDATE OF tb",
                (rs, i) -> new LearnerTrial(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
                        rs.getObject(4, OffsetDateTime.class), rs.getObject(5, UUID.class)),
                learnerUserId);
    }

    public List<LearnerRequest> pendingRequestsOfLearner(UUID learnerUserId) {
        return jdbc.query("SELECT cr.request_id, t.user_id FROM connection_requests cr "
                        + "JOIN tutors t ON t.tutor_id = cr.tutor_id JOIN learners l ON l.learner_id = cr.learner_id "
                        + "WHERE l.user_id = ? AND cr.status::text = 'PENDING' ORDER BY cr.created_at FOR UPDATE OF cr",
                (rs, i) -> new LearnerRequest(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)),
                learnerUserId);
    }

    /** Chỉ đọc: trạng thái lớp giữ nguyên. */
    public List<LearnerClass> openClassesOfLearner(UUID learnerUserId) {
        return jdbc.query("SELECT ls.space_id, ls.title, t.user_id FROM learning_spaces ls "
                        + "JOIN tutors t ON t.tutor_id = ls.tutor_id JOIN learners l ON l.learner_id = ls.learner_id "
                        + "WHERE l.user_id = ? AND ls.status::text IN ('ACTIVE', 'PENDING_CONFIRM') ORDER BY ls.title",
                (rs, i) -> new LearnerClass(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class)),
                learnerUserId);
    }

    private static Long longOrNull(ResultSet rs, int column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Integer intOrNull(ResultSet rs, int column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
