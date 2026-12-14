package com.kizuna.features.payment.service.impl;

import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.repository.AiQuotaRepository;
import com.kizuna.features.payment.repository.AiQuotaRepository.OwnedPlan;
import com.kizuna.features.payment.service.AiQuotaService;
import com.kizuna.features.payment.service.VnpayGatewayClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * FE-18 (research.md R1–R4). Hạn mức luôn tính từ gói hiện hành (Quản lý đổi số hoặc gia sư nâng cấp gói thì áp dụng ngay);
 * ai_feature_quotas chỉ đếm số lượt đã dùng trong ngày (giờ Việt Nam).
 */
@Slf4j
@Service
public class AiQuotaServiceImpl implements AiQuotaService {

    static final Set<String> STAFF_ROLES = Set.of("ROLE_ADMIN", "ROLE_MANAGER", "ROLE_ACADEMIC_OFFICER", "ROLE_CS_STAFF");
    static final String STAFF_PLAN = "Tài khoản vận hành";
    static final String TUTOR_NO_PLAN = "Bạn cần đăng ký gói hội viên để sử dụng tính năng AI.";
    static final String TUTOR_NO_AI = "Gói hội viên hiện tại chưa bao gồm tính năng AI.";
    static final String LEARNER_NO_PLAN =
            "Bạn cần tham gia lớp học với gia sư có gói hội viên còn hạn để sử dụng AI.";
    static final String LEARNER_NO_AI = "Gói hội viên của gia sư chưa bao gồm lượt AI cho học viên.";
    static final String OTHER_ROLE = "Tài khoản của bạn chưa được dùng tính năng AI.";

    /** Gói cao hơn: thời hạn dài hơn; cùng thời hạn thì nhiều lượt hơn (null = không giới hạn là cao nhất). */
    private static Comparator<OwnedPlan> tier(boolean forTutor) {
        return Comparator.comparingInt(OwnedPlan::durationMonths)
                .thenComparing(p -> limitRank(forTutor ? p.tutorDailyLimit() : p.learnerDailyLimit()));
    }

    /** Hạn mức đã tính: dailyLimit null = không giới hạn. */
    record Entitlement(String planName, Integer dailyLimit, String reason) {
        boolean unlimited() {
            return dailyLimit == null;
        }
    }

    private final AiQuotaRepository repository;
    private final Clock clock;

    @Autowired
    public AiQuotaServiceImpl(AiQuotaRepository repository) {
        this(repository, Clock.system(VnpayGatewayClient.VIETNAM));
    }

    public AiQuotaServiceImpl(AiQuotaRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public MembershipViews.AiQuotaView getQuota(User user) {
        LocalDate today = today();
        try {
            Entitlement e = resolve(user, today);
            int used = repository.findUsage(user.getUserId())
                    .filter(u -> today.equals(u.resetDate()))
                    .map(AiQuotaRepository.Usage::usedToday).orElse(0);
            OffsetDateTime resetAt = today.plusDays(1).atStartOfDay(VnpayGatewayClient.VIETNAM).toOffsetDateTime();
            if (e.unlimited()) {
                return new MembershipViews.AiQuotaView(e.planName(), null, used, null, true, resetAt, null);
            }
            return new MembershipViews.AiQuotaView(e.planName(), e.dailyLimit(), used,
                    Math.max(0, e.dailyLimit() - used), false, resetAt, e.reason());
        } catch (DataAccessException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    @Transactional
    public LocalDate consumeOne(User user) {
        LocalDate today = today();
        try {
            Entitlement e = resolve(user, today);
            if (e.unlimited()) {
                return null;
            }
            if (e.dailyLimit() <= 0) {
                throw new BusinessException(403, e.reason());
            }
            repository.ensureRow(user.getUserId(), today);
            if (repository.consume(user.getUserId(), today, e.dailyLimit()) == 0) {
                throw new BusinessException(429, exhaustedMessage(e.dailyLimit()));
            }
            return today;
        } catch (DataAccessException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    @Transactional
    public void refundOne(UUID userId, LocalDate chargedDate) {
        if (userId == null || chargedDate == null) {
            return;
        }
        try {
            repository.refund(userId, chargedDate);
        } catch (DataAccessException ex) {
            log.warn("Không hoàn được lượt AI của người dùng {}: {}", userId, ex.getClass().getSimpleName());
        }
    }

    static String exhaustedMessage(int dailyLimit) {
        return "Bạn đã dùng hết " + dailyLimit + " lượt AI hôm nay. Lượt sẽ được làm mới lúc 00:00 ngày mai.";
    }

    Entitlement resolve(User user, LocalDate today) {
        String role = user == null || user.getRole() == null ? null : user.getRole().getRoleName();
        if (role != null && STAFF_ROLES.contains(role)) {
            return new Entitlement(STAFF_PLAN, null, null);
        }
        if ("ROLE_TUTOR".equals(role)) {
            return tutorEntitlement(repository.findTutorPlans(user.getUserId(), today));
        }
        if ("ROLE_LEARNER".equals(role)) {
            return learnerEntitlement(repository.findLearnerTutorPlans(user.getUserId(), today));
        }
        return new Entitlement(null, 0, OTHER_ROLE);
    }

    static Entitlement tutorEntitlement(List<OwnedPlan> plans) {
        OwnedPlan best = plans.stream().max(tier(true)).orElse(null);
        if (best == null) {
            return new Entitlement(null, 0, TUTOR_NO_PLAN);
        }
        Integer limit = best.tutorDailyLimit();
        return new Entitlement(best.planName(), limit, limit != null && limit == 0 ? TUTOR_NO_AI : null);
    }

    /** Gói cao nhất của từng gia sư, rồi lấy mức học viên lớn nhất trong các gói đó. */
    static Entitlement learnerEntitlement(List<OwnedPlan> plans) {
        Map<UUID, OwnedPlan> perTutor = new LinkedHashMap<>();
        Comparator<OwnedPlan> tier = tier(false);
        for (OwnedPlan p : plans) {
            perTutor.merge(p.tutorId(), p, (a, b) -> tier.compare(a, b) >= 0 ? a : b);
        }
        Collection<OwnedPlan> tutorPlans = perTutor.values();
        OwnedPlan best = tutorPlans.stream()
                .max(Comparator.comparing(p -> limitRank(p.learnerDailyLimit()))).orElse(null);
        if (best == null) {
            return new Entitlement(null, 0, LEARNER_NO_PLAN);
        }
        Integer limit = best.learnerDailyLimit();
        return new Entitlement(best.planName(), limit, limit != null && limit == 0 ? LEARNER_NO_AI : null);
    }

    /** Thứ hạng của một mức lượt: không giới hạn (null) lớn nhất. */
    private static long limitRank(Integer limit) {
        return limit == null ? Long.MAX_VALUE : limit;
    }

    private static BusinessException unavailable(DataAccessException ex) {
        log.warn("Hạn mức AI chưa sẵn sàng (đã chạy migration 043 chưa?): {}", ex.getClass().getSimpleName());
        return new BusinessException(503, MSG_UNAVAILABLE);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(VnpayGatewayClient.VIETNAM));
    }
}
