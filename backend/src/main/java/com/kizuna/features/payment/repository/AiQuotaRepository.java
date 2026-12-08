package com.kizuna.features.payment.repository;

import com.kizuna.features.payment.dto.response.MembershipViews;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * FE-18: lượt AI / ngày của gói (2 cột mới của membership_plans, đọc / ghi bằng SQL vì entity MembershipPlan không ánh xạ)
 * và số lượt đã dùng (ai_feature_quotas). Bảng learning_spaces, tutors, learners chỉ được ĐỌC ở đây.
 */
@Repository
public class AiQuotaRepository {

    /** Một gói còn hiệu lực của gia sư (gói ACTIVE, end_date >= hôm nay). */
    public record OwnedPlan(UUID tutorId, String planName, int durationMonths, Integer tutorDailyLimit,
                            Integer learnerDailyLimit) {
    }

    public record Usage(int usedToday, LocalDate resetDate) {
    }

    private static final String OWNED_PLAN_COLUMNS = """
            SELECT m.tutor_id, p.plan_name, p.duration_months, p.tutor_daily_ai_limit, p.learner_daily_ai_limit
            FROM tutor_memberships m
            JOIN membership_plans p ON p.plan_id = m.plan_id
            """;

    private final JdbcTemplate jdbc;
    /** Đã thấy 2 cột lượt AI của gói (migration 043). Chưa thấy thì hỏi lại ở lần sau. */
    private volatile boolean limitColumnsSeen;

    public AiQuotaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * DB đã có 2 cột lượt AI của gói chưa. Hỏi information_schema (không bao giờ lỗi) để câu lỗi "thiếu cột" không làm
     * hỏng giao dịch đang mở của các API gói hội viên khi máy chưa chạy migration 043.
     */
    public boolean limitColumnsExist() {
        if (!limitColumnsSeen) {
            Integer count = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.columns
                    WHERE table_name = 'membership_plans'
                      AND column_name IN ('tutor_daily_ai_limit', 'learner_daily_ai_limit')
                    """, Integer.class);
            limitColumnsSeen = count != null && count == 2;
        }
        return limitColumnsSeen;
    }

    /** Lượt AI của các gói (một câu cho cả danh sách). */
    public Map<UUID, MembershipViews.AiLimitsView> findLimits(Collection<UUID> planIds) {
        Map<UUID, MembershipViews.AiLimitsView> result = new HashMap<>();
        if (planIds == null || planIds.isEmpty()) {
            return result;
        }
        String placeholders = String.join(", ", java.util.Collections.nCopies(planIds.size(), "?"));
        jdbc.query("SELECT plan_id, tutor_daily_ai_limit, learner_daily_ai_limit FROM membership_plans "
                        + "WHERE plan_id IN (" + placeholders + ")",
                rs -> {
                    result.put(rs.getObject("plan_id", UUID.class), new MembershipViews.AiLimitsView(
                            intOrNull(rs, "tutor_daily_ai_limit"), intOrNull(rs, "learner_daily_ai_limit")));
                },
                planIds.toArray());
        return result;
    }

    public int updateLimits(UUID planId, Integer tutorDailyLimit, Integer learnerDailyLimit) {
        return jdbc.update("UPDATE membership_plans SET tutor_daily_ai_limit = ?, learner_daily_ai_limit = ? "
                + "WHERE plan_id = ?", tutorDailyLimit, learnerDailyLimit, planId);
    }

    /** Gói còn hiệu lực của gia sư theo tài khoản người dùng. */
    public List<OwnedPlan> findTutorPlans(UUID tutorUserId, LocalDate today) {
        return jdbc.query(OWNED_PLAN_COLUMNS + """
                JOIN tutors t ON t.tutor_id = m.tutor_id
                WHERE t.user_id = ? AND m.status = 'ACTIVE' AND m.end_date >= ?
                """, (rs, i) -> ownedPlan(rs), tutorUserId, Date.valueOf(today));
    }

    /** Gói còn hiệu lực của các gia sư đang có lớp đang học / tạm dừng với học viên. */
    public List<OwnedPlan> findLearnerTutorPlans(UUID learnerUserId, LocalDate today) {
        return jdbc.query(OWNED_PLAN_COLUMNS + """
                WHERE m.status = 'ACTIVE' AND m.end_date >= ?
                  AND m.tutor_id IN (SELECT s.tutor_id FROM learning_spaces s
                                     JOIN learners l ON l.learner_id = s.learner_id
                                     WHERE l.user_id = ? AND s.status IN ('ACTIVE', 'PAUSED'))
                """, (rs, i) -> ownedPlan(rs), Date.valueOf(today), learnerUserId);
    }

    public Optional<Usage> findUsage(UUID userId) {
        return jdbc.query("SELECT used_today, reset_date FROM ai_feature_quotas WHERE user_id = ?",
                (rs, i) -> new Usage(rs.getInt("used_today"), rs.getDate("reset_date").toLocalDate()), userId)
                .stream().findFirst();
    }

    /** Tạo dòng đếm lượt nếu chưa có. */
    public void ensureRow(UUID userId, LocalDate today) {
        jdbc.update("""
                INSERT INTO ai_feature_quotas (user_id, daily_ai_drawing_limit, used_today, reset_date)
                VALUES (?, 0, 0, ?)
                ON CONFLICT (user_id) DO NOTHING
                """, userId, Date.valueOf(today));
    }

    /** Trừ 1 lượt nguyên tử; sang ngày mới thì đếm lại từ 1. Trả 0 khi đã hết lượt. */
    public int consume(UUID userId, LocalDate today, int dailyLimit) {
        Date day = Date.valueOf(today);
        return jdbc.update("""
                UPDATE ai_feature_quotas
                SET used_today = CASE WHEN reset_date < ? THEN 1 ELSE used_today + 1 END,
                    reset_date = ?, updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ? AND (reset_date < ? OR used_today < ?)
                """, day, day, userId, day, dailyLimit);
    }

    /** Hoàn 1 lượt đã trừ trong ngày chargedDate (sang ngày khác thì không còn gì để hoàn). */
    public int refund(UUID userId, LocalDate chargedDate) {
        return jdbc.update("""
                UPDATE ai_feature_quotas
                SET used_today = GREATEST(used_today - 1, 0), updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ? AND reset_date = ?
                """, userId, Date.valueOf(chargedDate));
    }

    private static OwnedPlan ownedPlan(ResultSet rs) throws SQLException {
        return new OwnedPlan(rs.getObject("tutor_id", UUID.class), rs.getString("plan_name"),
                rs.getInt("duration_months"), intOrNull(rs, "tutor_daily_ai_limit"),
                intOrNull(rs, "learner_daily_ai_limit"));
    }

    private static Integer intOrNull(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
