package com.kizuna.features.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.features.payment.dto.request.MembershipRequests;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.entity.MembershipPlan;
import com.kizuna.features.payment.repository.AiQuotaRepository;
import com.kizuna.features.payment.repository.MembershipPlanRepository;
import com.kizuna.features.payment.service.MembershipViewMapper;
import com.kizuna.features.payment.service.impl.MembershipPlanManagerServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** FE-18: Quản lý cấu hình lượt AI của gói; danh sách gói trả thông số. Không chạm DB. */
class MembershipPlanAiLimitsTest {

    private MembershipPlanRepository planRepository;
    private AiQuotaRepository aiRepository;
    private MembershipViewMapper mapper;
    private MembershipPlanManagerServiceImpl service;

    @BeforeEach
    void setUp() {
        planRepository = mock(MembershipPlanRepository.class);
        aiRepository = mock(AiQuotaRepository.class);
        mapper = new MembershipViewMapper(new ObjectMapper(), VnpaySignerTest.properties(""));
        ReflectionTestUtils.invokeSetterMethod(mapper, "aiQuotaRepository", aiRepository);
        service = new MembershipPlanManagerServiceImpl(planRepository, mapper);
        ReflectionTestUtils.invokeSetterMethod(service, "aiQuotaRepository", aiRepository);
        when(aiRepository.limitColumnsExist()).thenReturn(true);
        when(planRepository.findById(any())).thenAnswer(inv -> Optional.of(plan(inv.getArgument(0))));
    }

    private static MembershipPlan plan(UUID id) {
        return MembershipPlan.builder().planId(id).planName("Gói 3 tháng").durationMonths(3)
                .price(new BigDecimal("499000")).isActive(true).featuresJson("[]").build();
    }

    private static MembershipRequests.CreatePlanRequest create(Integer tutorAi, Integer learnerAi) {
        return new MembershipRequests.CreatePlanRequest("Gói 3 tháng", 3, 499_000L, List.of(), tutorAi, learnerAi);
    }

    @Test
    void createSavesBothLimitsIncludingUnlimited() {
        service.createPlan(create(50, null));

        verify(aiRepository).updateLimits(any(), eq(50), eq(null));
    }

    @Test
    void updateSavesLimits() {
        UUID id = UUID.randomUUID();

        service.updatePlan(id.toString(), new MembershipRequests.UpdatePlanRequest("Gói 3 tháng", 499_000L, List.of(),
                java.util.Optional.of(0), java.util.Optional.of(25)));

        verify(aiRepository).updateLimits(id, 0, 25);
    }

    @Test
    void updateWithoutAiFieldsKeepsCurrentLimits() {
        UUID id = UUID.randomUUID();

        service.updatePlan(id.toString(), new MembershipRequests.UpdatePlanRequest("Gói 3 tháng", 499_000L, List.of(), null, null));

        verify(aiRepository, never()).updateLimits(any(), any(), any());
    }

    @Test
    void updateWithOneAiFieldKeepsTheOther() {
        UUID id = UUID.randomUUID();
        when(aiRepository.findLimits(any())).thenReturn(Map.of(id, new MembershipViews.AiLimitsView(50, 20)));

        service.updatePlan(id.toString(), new MembershipRequests.UpdatePlanRequest("Gói 3 tháng", 499_000L, List.of(),
                java.util.Optional.of(60), null));

        verify(aiRepository).updateLimits(id, 60, 20);
    }

    @Test
    void explicitNullMeansUnlimited() {
        UUID id = UUID.randomUUID();

        service.updatePlan(id.toString(), new MembershipRequests.UpdatePlanRequest("Gói 3 tháng", 499_000L, List.of(),
                java.util.Optional.empty(), java.util.Optional.of(0)));

        verify(aiRepository).updateLimits(id, null, 0);
    }

    @Test
    void jsonAbsentFieldIsNullAndJsonNullIsEmptyOptional() throws Exception {
        // Cách Spring đọc JSON (có module Jdk8): không gửi trường = null (giữ nguyên), gửi null = Optional rỗng (không giới hạn)
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jdk8.Jdk8Module());
        var absent = json.readValue("{\"planName\":\"A\",\"price\":100000,\"benefits\":[]}", MembershipRequests.UpdatePlanRequest.class);
        var nulls = json.readValue("{\"planName\":\"A\",\"price\":100000,\"benefits\":[],\"tutorDailyAiLimit\":null,\"learnerDailyAiLimit\":15}",
                MembershipRequests.UpdatePlanRequest.class);

        assertThat(absent.tutorDailyAiLimit()).isNull();
        assertThat(absent.learnerDailyAiLimit()).isNull();
        assertThat(nulls.tutorDailyAiLimit()).isEmpty();
        assertThat(nulls.learnerDailyAiLimit()).contains(15);
    }

    @Test
    void jsonNonIntegerAiLimitIsRejectedWithMsg175InsteadOfBeingTruncated() throws Exception {
        // UC 12.11 AF-2: 2.5 không được cắt thành 2; chuỗi, số quá lớn cũng bị từ chối với MSG-175
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jdk8.Jdk8Module());
        for (String bad : new String[]{"2.5", "20.0", "\"5\"", "99999999999", "[]", "true"}) {
            var update = json.readValue("{\"planName\":\"A\",\"price\":100000,\"benefits\":[],\"tutorDailyAiLimit\":" + bad + "}",
                    MembershipRequests.UpdatePlanRequest.class);
            var create = json.readValue("{\"planName\":\"A\",\"durationMonths\":2,\"price\":100000,\"benefits\":[],\"learnerDailyAiLimit\":" + bad + "}",
                    MembershipRequests.CreatePlanRequest.class);
            assertThatThrownBy(() -> service.updatePlan(UUID.randomUUID().toString(), update))
                    .as("PUT với %s", bad).isInstanceOf(BadRequestException.class)
                    .hasMessage("Số lượt AI mỗi ngày phải là số nguyên từ 0 đến 10.000.");
            assertThatThrownBy(() -> service.createPlan(create))
                    .as("POST với %s", bad).isInstanceOf(BadRequestException.class);
        }
        var ok = json.readValue("{\"planName\":\"A\",\"price\":100000,\"benefits\":[],\"tutorDailyAiLimit\":20,\"learnerDailyAiLimit\":null}",
                MembershipRequests.UpdatePlanRequest.class);
        assertThat(ok.tutorDailyAiLimit()).contains(20);
        assertThat(ok.learnerDailyAiLimit()).isEmpty();
    }

    @Test
    void negativeOrTooLargeLimitIsRejectedBeforeSaving() {
        for (Integer bad : new Integer[]{-1, 10_001}) {
            assertThatThrownBy(() -> service.createPlan(create(bad, 10)))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessage("Số lượt AI mỗi ngày phải là số nguyên từ 0 đến 10.000.");
            assertThatThrownBy(() -> service.createPlan(create(10, bad))).isInstanceOf(BadRequestException.class);
        }
        verify(planRepository, never()).insertPlan(any(), anyString(), anyInt(), any(), anyString());
        verify(aiRepository, never()).updateLimits(any(), any(), any());
    }

    @Test
    void boundaryValuesAreAccepted() {
        service.createPlan(create(0, 10_000));

        verify(aiRepository).updateLimits(any(), eq(0), eq(10_000));
    }

    @Test
    void databaseWithoutMigrationSkipsLimitsAndStillSavesPlan() {
        when(aiRepository.limitColumnsExist()).thenReturn(false);

        MembershipViews.PlanManagerView view = service.createPlan(create(50, 20));

        verify(planRepository).insertPlan(any(), eq("Gói 3 tháng"), eq(3), any(), anyString());
        verify(aiRepository, never()).updateLimits(any(), any(), any());
        verify(aiRepository, never()).findLimits(any());
        assertThat(view.aiLimits()).isNull();
    }

    @Test
    void planListAttachesLimitsWithOneLookup() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(planRepository.findAllByOrderByDurationMonthsAscPriceAsc()).thenReturn(List.of(plan(a), plan(b)));
        when(aiRepository.findLimits(any())).thenReturn(Map.of(
                a, new MembershipViews.AiLimitsView(20, 10), b, new MembershipViews.AiLimitsView(null, 0)));

        List<MembershipViews.PlanManagerView> list = service.listPlans();

        verify(aiRepository, times(1)).findLimits(any());
        assertThat(list.get(0).aiLimits()).isEqualTo(new MembershipViews.AiLimitsView(20, 10));
        assertThat(list.get(1).aiLimits().tutorDailyLimit()).isNull();
        assertThat(list.get(1).aiLimits().learnerDailyLimit()).isZero();
    }

    @Test
    void tutorPlanCardsGetLimitsToo() {
        UUID a = UUID.randomUUID();
        when(aiRepository.findLimits(any())).thenReturn(Map.of(a, new MembershipViews.AiLimitsView(50, 20)));

        List<MembershipViews.PlanView> plans = mapper.plans(List.of(plan(a)));

        assertThat(plans.get(0).aiLimits()).isEqualTo(new MembershipViews.AiLimitsView(50, 20));
    }
}
