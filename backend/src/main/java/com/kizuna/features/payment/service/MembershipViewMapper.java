package com.kizuna.features.payment.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.features.payment.config.VnpayProperties;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.entity.MembershipPlan;
import com.kizuna.features.payment.entity.PaymentTransaction;
import com.kizuna.features.payment.entity.PaymentTransactionStatus;
import com.kizuna.features.payment.entity.TutorMembership;
import com.kizuna.features.payment.entity.TutorMembershipState;
import com.kizuna.features.payment.repository.AiQuotaRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Chuyển entity sang dữ liệu trả về FE-09.
 */
@Slf4j
@Component
public class MembershipViewMapper {

    private final ObjectMapper objectMapper;
    private final VnpayProperties properties;

    public MembershipViewMapper(ObjectMapper objectMapper, VnpayProperties properties) {
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /** FE-18: đọc lượt AI của gói; không có (test dựng tay) thì không gắn thông số. */
    private AiQuotaRepository aiQuotaRepository;

    @Autowired(required = false)
    void setAiQuotaRepository(AiQuotaRepository aiQuotaRepository) {
        this.aiQuotaRepository = aiQuotaRepository;
    }

    /** FE-18: lượt AI của các gói (1 câu SQL); rỗng khi DB chưa chạy migration 043 → giao diện không hiện thông số. */
    public Map<UUID, MembershipViews.AiLimitsView> aiLimits(List<MembershipPlan> plans) {
        if (aiQuotaRepository == null || plans == null || plans.isEmpty()) {
            return Map.of();
        }
        try {
            if (!aiQuotaRepository.limitColumnsExist()) {
                return Map.of();
            }
            return aiQuotaRepository.findLimits(plans.stream().map(MembershipPlan::getPlanId).toList());
        } catch (DataAccessException e) {
            log.warn("Không đọc được lượt AI của gói: {}", e.getClass().getSimpleName());
            return Map.of();
        }
    }

    public List<MembershipViews.PlanView> plans(List<MembershipPlan> plans) {
        Map<UUID, MembershipViews.AiLimitsView> limits = aiLimits(plans);
        return plans.stream().map(p -> plan(p, limits.get(p.getPlanId()))).toList();
    }

    public List<MembershipViews.PlanManagerView> planManagers(List<MembershipPlan> plans) {
        Map<UUID, MembershipViews.AiLimitsView> limits = aiLimits(plans);
        return plans.stream().map(p -> planManager(p, limits.get(p.getPlanId()))).toList();
    }

    public static long money(BigDecimal amount) {
        return amount == null ? 0L : amount.setScale(0, RoundingMode.HALF_UP).longValue();
    }

    public List<String> benefits(String featuresJson) {
        if (featuresJson == null || featuresJson.isBlank()) {
            return List.of();
        }
        try {
            List<String> values = objectMapper.readValue(featuresJson, new TypeReference<List<String>>() { });
            return values == null ? List.of() : values.stream().filter(v -> v != null && !v.isBlank()).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    public String benefitsJson(List<String> benefits) {
        try {
            return objectMapper.writeValueAsString(benefits == null ? List.of() : benefits);
        } catch (Exception e) {
            return "[]";
        }
    }

    public MembershipViews.PlanView plan(MembershipPlan plan, MembershipViews.AiLimitsView aiLimits) {
        return new MembershipViews.PlanView(plan.getPlanId(), plan.getPlanName(), plan.getDurationMonths(),
                money(plan.getPrice()), benefits(plan.getFeaturesJson()), aiLimits);
    }

    public MembershipViews.PlanManagerView planManager(MembershipPlan plan) {
        return planManagers(List.of(plan)).get(0);
    }

    public MembershipViews.PlanManagerView planManager(MembershipPlan plan, MembershipViews.AiLimitsView aiLimits) {
        boolean active = Boolean.TRUE.equals(plan.getIsActive());
        return new MembershipViews.PlanManagerView(plan.getPlanId(), plan.getPlanName(), plan.getDurationMonths(),
                money(plan.getPrice()), benefits(plan.getFeaturesJson()), active, MembershipLabels.planActive(active),
                plan.getCreatedAt(), aiLimits);
    }

    public MembershipViews.MembershipItemView membership(TutorMembership m, LocalDate today) {
        boolean running = m.getStatus() == TutorMembershipState.ACTIVE
                && !m.getStartDate().isAfter(today) && !m.getEndDate().isBefore(today);
        Long daysLeft = running ? ChronoUnit.DAYS.between(today, m.getEndDate()) + 1 : null;
        String status = m.getStatus() == TutorMembershipState.ACTIVE && m.getEndDate().isBefore(today)
                ? TutorMembershipState.EXPIRED.name() : m.getStatus().name();
        return new MembershipViews.MembershipItemView(m.getMembershipId(),
                m.getPlan() == null ? null : m.getPlan().getPlanName(),
                m.getStartDate(), m.getEndDate(), status,
                MembershipLabels.membershipStatus(m.getStatus(), m.getStartDate(), m.getEndDate(), today),
                money(m.getAmount()), daysLeft, m.getCreatedAt());
    }

    public boolean isStale(PaymentTransaction tx, OffsetDateTime now) {
        return tx.getStatus() == PaymentTransactionStatus.PENDING && tx.getTransactionTime() != null
                && tx.getTransactionTime().plusMinutes(properties.getExpireMinutes()).isBefore(now);
    }

    /**
     * Giao dịch còn chờ nhưng đã bỏ dở: quá 15 phút, hoặc (2026-12-12) gia sư đã tạo giao dịch mới hơn cho cùng gói
     * (bấm "Tiếp tục thanh toán" luôn tạo giao dịch mới vì VNPay không mở lại mã cũ). Hiển thị như thất bại,
     * nhưng bản ghi trong DB vẫn PENDING: nếu VNPay báo thanh toán muộn (IPN) thì vẫn kích hoạt gói và chuyển Thành công.
     */
    public boolean isAbandoned(PaymentTransaction tx, OffsetDateTime now, boolean superseded) {
        return tx.getStatus() == PaymentTransactionStatus.PENDING && (superseded || isStale(tx, now));
    }

    /** Mã trạng thái gửi cho giao diện (quyết định màu nhãn). */
    public String displayStatus(PaymentTransaction tx, OffsetDateTime now, boolean superseded) {
        return isAbandoned(tx, now, superseded) ? PaymentTransactionStatus.FAILED.name() : tx.getStatus().name();
    }

    public MembershipViews.PaymentView payment(PaymentTransaction tx, OffsetDateTime now, boolean superseded) {
        boolean abandoned = isAbandoned(tx, now, superseded);
        return new MembershipViews.PaymentView(tx.getTransactionId(),
                tx.getPlan() == null ? null : tx.getPlan().getPlanName(), money(tx.getAmount()),
                displayStatus(tx, now, superseded), MembershipLabels.transactionStatus(tx.getStatus(), abandoned),
                tx.getTransactionTime(), tx.getStatus() == PaymentTransactionStatus.PENDING && !abandoned);
    }

    public MembershipViews.TutorPaymentView tutorPayment(PaymentTransaction tx, OffsetDateTime now, boolean superseded) {
        return new MembershipViews.TutorPaymentView(tx.getTransactionId(),
                tx.getPlan() == null ? null : tx.getPlan().getPlanName(), money(tx.getAmount()),
                displayStatus(tx, now, superseded), MembershipLabels.transactionStatus(tx.getStatus(), isAbandoned(tx, now, superseded)),
                tx.getTransactionTime(), tx.getGatewayTransactionId());
    }
}
