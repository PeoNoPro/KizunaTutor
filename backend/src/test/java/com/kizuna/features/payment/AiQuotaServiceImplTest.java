package com.kizuna.features.payment;

import com.kizuna.core.entity.Role;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.repository.AiQuotaRepository;
import com.kizuna.features.payment.repository.AiQuotaRepository.OwnedPlan;
import com.kizuna.features.payment.repository.AiQuotaRepository.Usage;
import com.kizuna.features.payment.service.AiQuotaService;
import com.kizuna.features.payment.service.impl.AiQuotaServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** FE-18: lượt AI theo gói — hạn mức theo vai trò, ngày giờ Việt Nam, trừ / hoàn lượt. Không chạm DB. */
class AiQuotaServiceImplTest {

    /** 17:30 UTC ngày 08/12 = 00:30 ngày 09/12 giờ Việt Nam. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T17:30:00Z"), ZoneOffset.UTC);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);

    private AiQuotaRepository repository;
    private AiQuotaService service;

    @BeforeEach
    void setUp() {
        repository = mock(AiQuotaRepository.class);
        service = new AiQuotaServiceImpl(repository, CLOCK);
        when(repository.consume(any(), any(), anyInt())).thenReturn(1);
    }

    private static User user(String role) {
        return User.builder().userId(UUID.randomUUID()).role(Role.builder().roleName(role).build()).build();
    }

    private static OwnedPlan plan(UUID tutorId, String name, int months, Integer tutorLimit, Integer learnerLimit) {
        return new OwnedPlan(tutorId, name, months, tutorLimit, learnerLimit);
    }

    @Nested
    class Entitlement {

        @Test
        void staffAccountsAreUnlimited() {
            for (String role : List.of("ROLE_ADMIN", "ROLE_MANAGER", "ROLE_ACADEMIC_OFFICER", "ROLE_CS_STAFF")) {
                MembershipViews.AiQuotaView view = service.getQuota(user(role));
                assertThat(view.unlimited()).isTrue();
                assertThat(view.dailyLimit()).isNull();
                assertThat(view.remaining()).isNull();
            }
            verify(repository, never()).findTutorPlans(any(), any());
        }

        @Test
        void tutorWithoutPlanHasNoTurns() {
            User tutor = user("ROLE_TUTOR");
            when(repository.findTutorPlans(tutor.getUserId(), TODAY)).thenReturn(List.of());

            MembershipViews.AiQuotaView view = service.getQuota(tutor);

            assertThat(view.dailyLimit()).isZero();
            assertThat(view.remaining()).isZero();
            assertThat(view.reason()).isEqualTo("Bạn cần đăng ký gói hội viên để sử dụng tính năng AI.");
        }

        @Test
        void tutorGetsLimitOfHighestOwnedPlan() {
            User tutor = user("ROLE_TUTOR");
            UUID tutorId = UUID.randomUUID();
            when(repository.findTutorPlans(tutor.getUserId(), TODAY)).thenReturn(List.of(
                    plan(tutorId, "Gói Khởi Đầu", 1, 20, 10), plan(tutorId, "Gói Tiêu Chuẩn", 3, 50, 20)));

            MembershipViews.AiQuotaView view = service.getQuota(tutor);

            assertThat(view.planName()).isEqualTo("Gói Tiêu Chuẩn");
            assertThat(view.dailyLimit()).isEqualTo(50);
            assertThat(view.remaining()).isEqualTo(50);
            assertThat(view.reason()).isNull();
        }

        @Test
        void planWithZeroTurnsExplainsWhy() {
            User tutor = user("ROLE_TUTOR");
            when(repository.findTutorPlans(tutor.getUserId(), TODAY)).thenReturn(List.of(
                    plan(UUID.randomUUID(), "Gói cơ bản", 1, 0, 0)));

            assertThat(service.getQuota(tutor).reason()).isEqualTo("Gói hội viên hiện tại chưa bao gồm tính năng AI.");
            assertThatThrownBy(() -> service.consumeOne(tutor))
                    .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.status()).isEqualTo(403));
            verify(repository, never()).consume(any(), any(), anyInt());
        }

        @Test
        void learnerUsesBestPlanAmongTutorsUsingEachTutorsHighestPlan() {
            User learner = user("ROLE_LEARNER");
            UUID tutorA = UUID.randomUUID();
            UUID tutorB = UUID.randomUUID();
            // Gia sư A: gói cao nhất là 6 tháng (10 lượt học viên), gói 1 tháng cũ không tính
            when(repository.findLearnerTutorPlans(learner.getUserId(), TODAY)).thenReturn(List.of(
                    plan(tutorA, "A 1 tháng", 1, 20, 30), plan(tutorA, "A 6 tháng", 6, 100, 10),
                    plan(tutorB, "B 3 tháng", 3, 50, 20)));

            MembershipViews.AiQuotaView view = service.getQuota(learner);

            assertThat(view.dailyLimit()).isEqualTo(20);
            assertThat(view.planName()).isEqualTo("B 3 tháng");
        }

        @Test
        void learnerIsUnlimitedWhenAnyTutorPlanIsUnlimited() {
            User learner = user("ROLE_LEARNER");
            when(repository.findLearnerTutorPlans(learner.getUserId(), TODAY)).thenReturn(List.of(
                    plan(UUID.randomUUID(), "Có giới hạn", 3, 50, 20), plan(UUID.randomUUID(), "Không giới hạn", 6, 100, null)));

            assertThat(service.getQuota(learner).unlimited()).isTrue();
        }

        @Test
        void learnerWithoutTutorPlanHasNoTurns() {
            User learner = user("ROLE_LEARNER");
            when(repository.findLearnerTutorPlans(learner.getUserId(), TODAY)).thenReturn(List.of());

            MembershipViews.AiQuotaView view = service.getQuota(learner);

            assertThat(view.dailyLimit()).isZero();
            assertThat(view.reason())
                    .isEqualTo("Bạn cần tham gia lớp học với gia sư có gói hội viên còn hạn để sử dụng AI.");
        }
    }

    @Nested
    class DailyUsage {

        private User tutor;

        @BeforeEach
        void tutorWithTwentyTurns() {
            tutor = user("ROLE_TUTOR");
            when(repository.findTutorPlans(tutor.getUserId(), TODAY)).thenReturn(List.of(
                    plan(UUID.randomUUID(), "Gói Khởi Đầu", 1, 20, 10)));
        }

        @Test
        void usageFromYesterdayCountsAsZero() {
            when(repository.findUsage(tutor.getUserId())).thenReturn(Optional.of(new Usage(20, TODAY.minusDays(1))));

            MembershipViews.AiQuotaView view = service.getQuota(tutor);

            assertThat(view.usedToday()).isZero();
            assertThat(view.remaining()).isEqualTo(20);
        }

        @Test
        void remainingNeverNegativeWhenLimitWasLowered() {
            when(repository.findUsage(tutor.getUserId())).thenReturn(Optional.of(new Usage(25, TODAY)));

            MembershipViews.AiQuotaView view = service.getQuota(tutor);

            assertThat(view.usedToday()).isEqualTo(25);
            assertThat(view.remaining()).isZero();
        }

        @Test
        void resetIsNextMidnightVietnamTime() {
            assertThat(service.getQuota(tutor).resetAt())
                    .isEqualTo(OffsetDateTime.parse("2026-12-10T00:00:00+07:00"));
        }

        @Test
        void consumeUsesVietnamDateAndPlanLimit() {
            assertThat(service.consumeOne(tutor)).isEqualTo(TODAY);

            verify(repository).ensureRow(tutor.getUserId(), TODAY);
            verify(repository).consume(tutor.getUserId(), TODAY, 20);
        }

        @Test
        void exhaustedTurnsGive429WithVietnameseMessage() {
            when(repository.consume(any(), any(), anyInt())).thenReturn(0);

            assertThatThrownBy(() -> service.consumeOne(tutor))
                    .isInstanceOfSatisfying(BusinessException.class, e -> {
                        assertThat(e.status()).isEqualTo(429);
                        assertThat(e.getMessage()).isEqualTo(
                                "Bạn đã dùng hết 20 lượt AI hôm nay. Lượt sẽ được làm mới lúc 00:00 ngày mai.");
                    });
        }

        @Test
        void unlimitedPlanDoesNotTouchCounter() {
            when(repository.findTutorPlans(tutor.getUserId(), TODAY)).thenReturn(List.of(
                    plan(UUID.randomUUID(), "Không giới hạn", 6, null, null)));

            assertThat(service.consumeOne(tutor)).as("không đếm lượt nên không có ngày để hoàn").isNull();

            verify(repository, never()).consume(any(), any(), anyInt());
        }

        @Test
        void managerChangeAppliesToNextCheck() {
            when(repository.findTutorPlans(tutor.getUserId(), TODAY)).thenReturn(
                    List.of(plan(UUID.randomUUID(), "Gói", 1, 20, 10)),
                    List.of(plan(UUID.randomUUID(), "Gói", 1, 60, 10)));

            service.consumeOne(tutor);
            service.consumeOne(tutor);

            verify(repository).consume(tutor.getUserId(), TODAY, 20);
            verify(repository).consume(tutor.getUserId(), TODAY, 60);
        }

        @Test
        void refundTargetsTheChargedDayAndSwallowsErrors() {
            service.refundOne(tutor.getUserId(), TODAY);
            verify(repository).refund(tutor.getUserId(), TODAY);

            doThrow(new DataAccessResourceFailureException("down")).when(repository).refund(any(), any());
            service.refundOne(tutor.getUserId(), TODAY);
        }

        @Test
        void databaseNotReadyGives503() {
            when(repository.findTutorPlans(any(), any())).thenThrow(new DataAccessResourceFailureException("no column"));

            assertThatThrownBy(() -> service.consumeOne(tutor))
                    .isInstanceOfSatisfying(BusinessException.class, e -> {
                        assertThat(e.status()).isEqualTo(503);
                        assertThat(e.getMessage()).isEqualTo(AiQuotaService.MSG_UNAVAILABLE);
                    });
            assertThatThrownBy(() -> service.getQuota(tutor)).isInstanceOf(BusinessException.class);
            verify(repository, never()).consume(any(), eq(TODAY), anyInt());
        }
    }
}
