package com.kizuna.features.payment.service.impl;

import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.exception.ResourceNotFoundException;
import com.kizuna.features.payment.dto.request.MembershipRequests;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.entity.MembershipPlan;
import com.kizuna.features.payment.repository.AiQuotaRepository;
import com.kizuna.features.payment.repository.MembershipPlanRepository;
import com.kizuna.features.payment.service.MembershipPlanManagerService;
import com.kizuna.features.payment.service.MembershipViewMapper;
import com.kizuna.features.payment.service.PaymentMessages;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Giá mới chỉ áp dụng cho giao dịch tạo sau thời điểm lưu (FR-015): giao dịch và gói đã mua lưu số tiền riêng.
 * Số tháng không đổi sau khi tạo; không xóa gói (FR-014).
 */
@Service
public class MembershipPlanManagerServiceImpl implements MembershipPlanManagerService {

    static final long MIN_PRICE = 10_000L;
    static final long MAX_PRICE = 100_000_000L;
    static final int MAX_BENEFITS = 20;
    static final int MAX_BENEFIT_LENGTH = 200;
    static final String BENEFIT_INVALID = "Mỗi gói có tối đa 20 quyền lợi, mỗi quyền lợi tối đa 200 ký tự.";
    /** FE-18: lượt AI / ngày của gói. */
    static final int MAX_AI_LIMIT = 10_000;
    static final String AI_LIMIT_INVALID = "Số lượt AI mỗi ngày phải là số nguyên từ 0 đến 10.000.";

    private final MembershipPlanRepository planRepository;
    private final MembershipViewMapper mapper;

    public MembershipPlanManagerServiceImpl(MembershipPlanRepository planRepository, MembershipViewMapper mapper) {
        this.planRepository = planRepository;
        this.mapper = mapper;
    }

    /** FE-18: lưu lượt AI của gói; không có (test dựng tay) thì bỏ qua. */
    private AiQuotaRepository aiQuotaRepository;

    @Autowired(required = false)
    void setAiQuotaRepository(AiQuotaRepository aiQuotaRepository) {
        this.aiQuotaRepository = aiQuotaRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MembershipViews.PlanManagerView> listPlans() {
        return mapper.planManagers(planRepository.findAllByOrderByDurationMonthsAscPriceAsc());
    }

    @Override
    @Transactional
    public MembershipViews.PlanManagerView createPlan(MembershipRequests.CreatePlanRequest request) {
        String name = normalizeName(request.planName());
        long price = validatePrice(request.price());
        List<String> benefits = normalizeBenefits(request.benefits());
        Integer tutorAi = validateAiLimit(request.tutorDailyAiLimit());
        Integer learnerAi = validateAiLimit(request.learnerDailyAiLimit());
        if (planRepository.existsByPlanNameIgnoreCase(name)) {
            throw new ConflictException(PaymentMessages.PLAN_NAME_DUPLICATE);
        }
        UUID planId = UUID.randomUUID();
        planRepository.insertPlan(planId, name, request.durationMonths(), BigDecimal.valueOf(price),
                mapper.benefitsJson(benefits));
        saveAiLimits(planId, tutorAi, learnerAi);
        return mapper.planManager(load(planId));
    }

    @Override
    @Transactional
    public MembershipViews.PlanManagerView updatePlan(String planIdText, MembershipRequests.UpdatePlanRequest request) {
        UUID planId = TutorMembershipServiceImpl.parseId(planIdText, PaymentMessages.PLAN_NOT_FOUND);
        load(planId);
        String name = normalizeName(request.planName());
        long price = validatePrice(request.price());
        List<String> benefits = normalizeBenefits(request.benefits());
        java.util.Optional<Integer> tutorAi = request.tutorDailyAiLimit();
        java.util.Optional<Integer> learnerAi = request.learnerDailyAiLimit();
        if (tutorAi != null) validateAiLimit(tutorAi.orElse(null));
        if (learnerAi != null) validateAiLimit(learnerAi.orElse(null));
        if (planRepository.existsByPlanNameIgnoreCaseAndPlanIdNot(name, planId)) {
            throw new ConflictException(PaymentMessages.PLAN_NAME_DUPLICATE);
        }
        planRepository.updatePlan(planId, name, BigDecimal.valueOf(price), mapper.benefitsJson(benefits));
        updateAiLimits(planId, tutorAi, learnerAi);
        return mapper.planManager(load(planId));
    }

    @Override
    @Transactional
    public MembershipViews.PlanManagerView setActive(String planIdText, boolean active) {
        UUID planId = TutorMembershipServiceImpl.parseId(planIdText, PaymentMessages.PLAN_NOT_FOUND);
        MembershipPlan plan = load(planId);
        if (Boolean.TRUE.equals(plan.getIsActive()) != active) {
            planRepository.updateActive(planId, active);
        }
        return mapper.planManager(load(planId));
    }

    /** Sửa gói: trường lượt AI không được gửi thì giữ nguyên số đang có (không tự đổi thành "không giới hạn"). */
    private void updateAiLimits(UUID planId, java.util.Optional<Integer> tutorAi, java.util.Optional<Integer> learnerAi) {
        if (tutorAi == null && learnerAi == null) {
            return;
        }
        if (aiQuotaRepository == null || !aiQuotaRepository.limitColumnsExist()) {
            return;
        }
        MembershipViews.AiLimitsView current = (tutorAi == null || learnerAi == null)
                ? aiQuotaRepository.findLimits(List.of(planId)).get(planId) : null;
        Integer tutor = tutorAi != null ? tutorAi.orElse(null) : (current == null ? null : current.tutorDailyLimit());
        Integer learner = learnerAi != null ? learnerAi.orElse(null) : (current == null ? null : current.learnerDailyLimit());
        aiQuotaRepository.updateLimits(planId, tutor, learner);
    }

    /** Lưu lượt AI của gói; DB chưa chạy migration 043 thì bỏ qua (giao diện cũng không hiện 2 ô này). */
    private void saveAiLimits(UUID planId, Integer tutorAi, Integer learnerAi) {
        if (aiQuotaRepository != null && aiQuotaRepository.limitColumnsExist()) {
            aiQuotaRepository.updateLimits(planId, tutorAi, learnerAi);
        }
    }

    /** null = không giới hạn; khác null phải trong 0–10.000. */
    static Integer validateAiLimit(Integer value) {
        if (value != null && (value < 0 || value > MAX_AI_LIMIT)) {
            throw new BadRequestException(AI_LIMIT_INVALID);
        }
        return value;
    }

    private MembershipPlan load(UUID planId) {
        return planRepository.findById(planId)
                .orElseThrow(() -> new ResourceNotFoundException(PaymentMessages.PLAN_NOT_FOUND));
    }

    static String normalizeName(String value) {
        String name = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) {
            throw new BadRequestException("Vui lòng nhập tên gói.");
        }
        if (name.length() > 100) {
            throw new BadRequestException("Tên gói tối đa 100 ký tự.");
        }
        return name;
    }

    static long validatePrice(Long price) {
        if (price == null || price < MIN_PRICE || price > MAX_PRICE) {
            throw new BadRequestException(PaymentMessages.MSG36_PRICE_RANGE);
        }
        return price;
    }

    static List<String> normalizeBenefits(List<String> benefits) {
        List<String> result = new ArrayList<>();
        if (benefits == null) {
            return result;
        }
        for (String benefit : benefits) {
            String text = benefit == null ? "" : benefit.trim();
            if (text.isEmpty()) {
                continue;
            }
            if (text.length() > MAX_BENEFIT_LENGTH) {
                throw new BadRequestException(BENEFIT_INVALID);
            }
            result.add(text);
        }
        if (result.size() > MAX_BENEFITS) {
            throw new BadRequestException(BENEFIT_INVALID);
        }
        return result;
    }
}
