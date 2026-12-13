package com.kizuna.features.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.exception.ResourceNotFoundException;
import com.kizuna.features.payment.dto.request.MembershipRequests.CreatePlanRequest;
import com.kizuna.features.payment.dto.request.MembershipRequests.UpdatePlanRequest;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.entity.MembershipPlan;
import com.kizuna.features.payment.repository.AiQuotaRepository;
import com.kizuna.features.payment.repository.MembershipPlanRepository;
import com.kizuna.features.payment.service.MembershipViewMapper;
import com.kizuna.features.payment.service.PaymentMessages;
import com.kizuna.features.payment.service.impl.MembershipPlanManagerServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của MembershipPlanManagerService (Manager cấu hình gói hội viên). */
class MembershipPlanManagerServiceUnitTest {


    MembershipPlanRepository planRepository;
    AiQuotaRepository aiQuotaRepository;
    MembershipPlanManagerServiceImpl service;

    @BeforeEach
    void setUp() {
        planRepository = mock(MembershipPlanRepository.class);
        aiQuotaRepository = mock(AiQuotaRepository.class);
        when(aiQuotaRepository.limitColumnsExist()).thenReturn(true);
        service = new MembershipPlanManagerServiceImpl(planRepository, new MembershipViewMapper(new ObjectMapper(), PaymentTestData.properties("")));
        ReflectionTestUtils.setField(service, "aiQuotaRepository", aiQuotaRepository);
    }

    static MembershipPlan plan(String name, int months, boolean active) {
        return MembershipPlan.builder().planId(UUID.randomUUID()).planName(name).durationMonths(months)
                .price(new BigDecimal("199000")).isActive(active).featuresJson("[\"A\"]").build();
    }

    MembershipPlan stored(boolean active) {
        MembershipPlan p = plan("Gói 1 tháng", 1, active);
        when(planRepository.findById(p.getPlanId())).thenReturn(Optional.of(p));
        return p;
    }

    void insertSucceeds() {
        when(planRepository.findById(any())).thenAnswer(inv -> Optional.of(MembershipPlan.builder().planId(inv.getArgument(0))
                .planName("Gói").durationMonths(12).price(new BigDecimal("1500000")).isActive(true).featuresJson("[\"A\",\"B\"]").build()));
    }

    static CreatePlanRequest create(String name, Long price, List<String> benefits, Integer tutorAi, Integer learnerAi) {
        return new CreatePlanRequest(name, 12, price, benefits, tutorAi, learnerAi);
    }

    @Nested
    class ListPlans {

        @Test
        void includesStopped() {
            when(planRepository.findAllByOrderByDurationMonthsAscPriceAsc()).thenReturn(List.of(plan("A", 1, true), plan("B", 3, false)));
            assertEquals(2, service.listPlans().size());
        }

        @Test
        void stoppedLabel() {
            when(planRepository.findAllByOrderByDurationMonthsAscPriceAsc()).thenReturn(List.of(plan("B", 3, false)));
            MembershipViews.PlanManagerView v = service.listPlans().get(0);
            assertFalse(v.active());
            assertEquals("Ngừng bán", v.activeLabel());
        }

        @Test
        void aiLimits() {
            MembershipPlan p = plan("A", 1, true);
            when(planRepository.findAllByOrderByDurationMonthsAscPriceAsc()).thenReturn(List.of(p));
            MembershipViewMapper mapper = new MembershipViewMapper(new ObjectMapper(), PaymentTestData.properties(""));
            ReflectionTestUtils.setField(mapper, "aiQuotaRepository", aiQuotaRepository);
            when(aiQuotaRepository.findLimits(any())).thenReturn(Map.of(p.getPlanId(), new MembershipViews.AiLimitsView(20, 5)));
            MembershipPlanManagerServiceImpl withLimits = new MembershipPlanManagerServiceImpl(planRepository, mapper);
            assertEquals(new MembershipViews.AiLimitsView(20, 5), withLimits.listPlans().get(0).aiLimits());
        }

        @Test
        void none() {
            assertTrue(service.listPlans().isEmpty());
        }

        @Test
        void noAiData() {
            when(planRepository.findAllByOrderByDurationMonthsAscPriceAsc()).thenReturn(List.of(plan("A", 1, true)));
            assertNull(service.listPlans().get(0).aiLimits());
        }
    }

    @Nested
    class CreatePlan {

        @Test
        void creates() {
            insertSucceeds();
            MembershipViews.PlanManagerView v = service.createPlan(create("  Gói 12 tháng ", 1_500_000L, List.of(" A ", "", "B"), null, null));
            verify(planRepository).insertPlan(any(), eq("Gói 12 tháng"), eq(12), eq(BigDecimal.valueOf(1_500_000L)), eq("[\"A\",\"B\"]"));
            assertTrue(v.active());
        }

        @Test
        void aiLimits() {
            insertSucceeds();
            service.createPlan(create("Gói mới", 100_000L, List.of(), 20, null));
            verify(aiQuotaRepository).updateLimits(any(), eq(20), isNull());
        }

        @Test
        void priceLimits() {
            insertSucceeds();
            service.createPlan(create("Gói A", 10_000L, List.of(), null, null));
            service.createPlan(create("Gói B", 100_000_000L, List.of(), null, null));
            verify(planRepository, times(2)).insertPlan(any(), any(), anyInt(), any(), any());
        }

        @Test
        void priceTooLow() {
            assertEquals(PaymentMessages.MSG36_PRICE_RANGE, assertThrows(BadRequestException.class,
                    () -> service.createPlan(create("Gói mới", 9_999L, List.of(), null, null))).getMessage());
            verify(planRepository, never()).insertPlan(any(), any(), anyInt(), any(), any());
        }

        @Test
        void tooLong() {
            assertEquals("Tên gói tối đa 100 ký tự.", assertThrows(BadRequestException.class,
                    () -> service.createPlan(create("G".repeat(101), 100_000L, List.of(), null, null))).getMessage());
            List<String> many = IntStream.range(0, 21).mapToObj(i -> "Q" + i).toList();
            assertThrows(BadRequestException.class, () -> service.createPlan(create("Gói mới", 100_000L, many, null, null)));
            assertEquals("Số lượt AI mỗi ngày phải là số nguyên từ 0 đến 10.000.", assertThrows(BadRequestException.class,
                    () -> service.createPlan(create("Gói mới", 100_000L, List.of(), 10_001, null))).getMessage());
        }

        @Test
        void duplicateName() {
            when(planRepository.existsByPlanNameIgnoreCase("GÓI 6 THÁNG")).thenReturn(true);
            assertEquals(PaymentMessages.PLAN_NAME_DUPLICATE, assertThrows(ConflictException.class,
                    () -> service.createPlan(create("GÓI 6 THÁNG", 100_000L, List.of(), null, null))).getMessage());
        }

        @Test
        void nameRequired() {
            assertEquals("Vui lòng nhập tên gói.", assertThrows(BadRequestException.class,
                    () -> service.createPlan(create("   ", 100_000L, List.of(), null, null))).getMessage());
        }
    }

    @Nested
    class UpdatePlan {

        @Test
        void updates() {
            MembershipPlan p = stored(true);
            service.updatePlan(p.getPlanId().toString(), new UpdatePlanRequest("Gói 1 tháng mới", 250_000L, List.of("A", "B"), null, null));
            verify(planRepository).updatePlan(p.getPlanId(), "Gói 1 tháng mới", BigDecimal.valueOf(250_000L), "[\"A\",\"B\"]");
        }

        @Test
        void keepsUnsentLimit() {
            MembershipPlan p = stored(true);
            when(aiQuotaRepository.findLimits(any())).thenReturn(Map.of(p.getPlanId(), new MembershipViews.AiLimitsView(20, 5)));
            service.updatePlan(p.getPlanId().toString(), new UpdatePlanRequest("Gói 1 tháng", 199_000L, List.of(), Optional.of(30), null));
            verify(aiQuotaRepository).updateLimits(p.getPlanId(), 30, 5);
        }

        @Test
        void unlimited() {
            MembershipPlan p = stored(true);
            service.updatePlan(p.getPlanId().toString(), new UpdatePlanRequest("Gói 1 tháng", 199_000L, List.of(), Optional.of(0), Optional.empty()));
            verify(aiQuotaRepository).updateLimits(p.getPlanId(), 0, null);
        }

        @Test
        void priceTooHigh() {
            MembershipPlan p = stored(true);
            assertEquals(PaymentMessages.MSG36_PRICE_RANGE, assertThrows(BadRequestException.class, () -> service.updatePlan(
                    p.getPlanId().toString(), new UpdatePlanRequest("Gói 1 tháng", 100_000_001L, List.of(), null, null))).getMessage());
            verify(planRepository, never()).updatePlan(any(), any(), any(), any());
        }

        @Test
        void duplicateName() {
            MembershipPlan p = stored(true);
            when(planRepository.existsByPlanNameIgnoreCaseAndPlanIdNot("Gói 3 tháng", p.getPlanId())).thenReturn(true);
            assertThrows(ConflictException.class, () -> service.updatePlan(p.getPlanId().toString(),
                    new UpdatePlanRequest("Gói 3 tháng", 199_000L, List.of(), null, null)));
        }

        @Test
        void unknownPlan() {
            UpdatePlanRequest r = new UpdatePlanRequest("Gói", 199_000L, List.of(), null, null);
            assertEquals(PaymentMessages.PLAN_NOT_FOUND, assertThrows(ResourceNotFoundException.class,
                    () -> service.updatePlan(UUID.randomUUID().toString(), r)).getMessage());
            assertThrows(ResourceNotFoundException.class, () -> service.updatePlan("abc", r));
        }
    }

    @Nested
    class SetActive {

        void updateChangesEntity(MembershipPlan p) {
            doAnswer(inv -> {
                p.setIsActive(inv.getArgument(1));
                return 1;
            }).when(planRepository).updateActive(any(), anyBoolean());
        }

        @Test
        void stop() {
            MembershipPlan p = stored(true);
            updateChangesEntity(p);
            MembershipViews.PlanManagerView v = service.setActive(p.getPlanId().toString(), false);
            verify(planRepository).updateActive(p.getPlanId(), false);
            assertEquals("Ngừng bán", v.activeLabel());
        }

        @Test
        void open() {
            MembershipPlan p = stored(false);
            updateChangesEntity(p);
            assertEquals("Đang mở bán", service.setActive(p.getPlanId().toString(), true).activeLabel());
        }

        @Test
        void sameState() {
            MembershipPlan p = stored(false);
            service.setActive(p.getPlanId().toString(), false);
            verify(planRepository, never()).updateActive(any(), anyBoolean());
        }

        @Test
        void unknown() {
            assertEquals(PaymentMessages.PLAN_NOT_FOUND, assertThrows(ResourceNotFoundException.class,
                    () -> service.setActive(UUID.randomUUID().toString(), true)).getMessage());
        }

        @Test
        void malformedId() {
            assertThrows(ResourceNotFoundException.class, () -> service.setActive("abc", true));
            verify(planRepository, never()).updateActive(any(), anyBoolean());
        }
    }
}
