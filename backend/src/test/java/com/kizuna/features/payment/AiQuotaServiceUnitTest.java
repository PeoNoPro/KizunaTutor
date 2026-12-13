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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của AiQuotaService (FE-18 lượt AI mỗi ngày theo gói hội viên). */
class AiQuotaServiceUnitTest {

    /** 17:30 UTC 08/12 = 00:30 09/12 giờ Việt Nam. */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T17:30:00Z"), ZoneOffset.UTC);
    static final LocalDate TODAY = LocalDate.of(2026, 12, 9);

    AiQuotaRepository repository;
    AiQuotaService service;

    @BeforeEach
    void setUp() {
        repository = mock(AiQuotaRepository.class);
        service = new AiQuotaServiceImpl(repository, CLOCK);
        when(repository.consume(any(), any(), anyInt())).thenReturn(1);
    }

    static User user(String role) {
        return User.builder().userId(UUID.randomUUID()).role(Role.builder().roleName(role).build()).build();
    }

    static OwnedPlan plan(UUID tutorId, String name, int months, Integer tutorLimit, Integer learnerLimit) {
        return new OwnedPlan(tutorId, name, months, tutorLimit, learnerLimit);
    }

    User tutorWith(OwnedPlan... plans) {
        User u = user("ROLE_TUTOR");
        when(repository.findTutorPlans(u.getUserId(), TODAY)).thenReturn(List.of(plans));
        return u;
    }

    @Nested
    class GetQuota {

        @Test
        void tutorHighestPlan() {
            UUID t = UUID.randomUUID();
            User u = tutorWith(plan(t, "Gói Khởi Đầu", 1, 20, 10), plan(t, "Gói Tiêu Chuẩn", 3, 50, 20));
            when(repository.findUsage(u.getUserId())).thenReturn(Optional.of(new Usage(12, TODAY)));
            MembershipViews.AiQuotaView v = service.getQuota(u);
            assertEquals("Gói Tiêu Chuẩn", v.planName());
            assertEquals(50, v.dailyLimit());
            assertEquals(38, v.remaining());
            assertEquals(TODAY.plusDays(1), v.resetAt().toLocalDate());
        }

        @Test
        void learnerHighestTutor() {
            User u = user("ROLE_LEARNER");
            when(repository.findLearnerTutorPlans(u.getUserId(), TODAY)).thenReturn(List.of(
                    plan(UUID.randomUUID(), "A", 1, 20, 10), plan(UUID.randomUUID(), "B", 1, 20, 30)));
            assertEquals(30, service.getQuota(u).dailyLimit());
        }

        @Test
        void staffUnlimited() {
            MembershipViews.AiQuotaView v = service.getQuota(user("ROLE_MANAGER"));
            assertTrue(v.unlimited());
            assertNull(v.remaining());
        }

        @Test
        void newDay() {
            User u = tutorWith(plan(UUID.randomUUID(), "Gói", 3, 50, 20));
            when(repository.findUsage(u.getUserId())).thenReturn(Optional.of(new Usage(40, TODAY.minusDays(1))));
            MembershipViews.AiQuotaView v = service.getQuota(u);
            assertEquals(0, v.usedToday());
            assertEquals(50, v.remaining());
        }

        @Test
        void noPlan() {
            MembershipViews.AiQuotaView v = service.getQuota(tutorWith());
            assertEquals(0, v.dailyLimit());
            assertEquals("Bạn cần đăng ký gói hội viên để sử dụng tính năng AI.", v.reason());
        }

        @Test
        void dbNotReady() {
            User u = user("ROLE_TUTOR");
            when(repository.findTutorPlans(any(), any())).thenThrow(new DataAccessResourceFailureException("x"));
            BusinessException e = assertThrows(BusinessException.class, () -> service.getQuota(u));
            assertEquals(503, e.status());
            assertEquals(AiQuotaService.MSG_UNAVAILABLE, e.getMessage());
        }
    }

    @Nested
    class ConsumeOne {

        @Test
        void consumes() {
            User u = tutorWith(plan(UUID.randomUUID(), "Gói", 3, 50, 20));
            assertEquals(TODAY, service.consumeOne(u));
            verify(repository).ensureRow(u.getUserId(), TODAY);
            verify(repository).consume(u.getUserId(), TODAY, 50);
        }

        @Test
        void unlimitedPlan() {
            User u = tutorWith(plan(UUID.randomUUID(), "Gói", 12, null, null));
            assertNull(service.consumeOne(u));
            verify(repository, never()).consume(any(), any(), anyInt());
        }

        @Test
        void exhausted() {
            User u = tutorWith(plan(UUID.randomUUID(), "Gói", 3, 50, 20));
            when(repository.consume(any(), any(), anyInt())).thenReturn(0);
            BusinessException e = assertThrows(BusinessException.class, () -> service.consumeOne(u));
            assertEquals(429, e.status());
            assertEquals("Bạn đã dùng hết 50 lượt AI hôm nay. Lượt sẽ được làm mới lúc 00:00 ngày mai.", e.getMessage());
        }

        @Test
        void zeroTurns() {
            User u = tutorWith(plan(UUID.randomUUID(), "Gói cơ bản", 1, 0, 0));
            BusinessException e = assertThrows(BusinessException.class, () -> service.consumeOne(u));
            assertEquals(403, e.status());
            verify(repository, never()).consume(any(), any(), anyInt());
        }

        @Test
        void otherRole() {
            assertEquals(403, assertThrows(BusinessException.class, () -> service.consumeOne(user("ROLE_GUEST"))).status());
        }

        @Test
        void dbError() {
            User u = tutorWith(plan(UUID.randomUUID(), "Gói", 3, 50, 20));
            doThrow(new DataAccessResourceFailureException("x")).when(repository).ensureRow(any(), any());
            assertEquals(503, assertThrows(BusinessException.class, () -> service.consumeOne(u)).status());
        }
    }

    @Nested
    class RefundOne {

        @Test
        void refunds() {
            UUID id = UUID.randomUUID();
            service.refundOne(id, TODAY);
            verify(repository).refund(id, TODAY);
        }

        @Test
        void chargedDateKept() {
            UUID id = UUID.randomUUID();
            service.refundOne(id, TODAY.minusDays(1));
            verify(repository).refund(id, TODAY.minusDays(1));
        }

        @Test
        void nullDate() {
            service.refundOne(UUID.randomUUID(), null);
            verifyNoInteractions(repository);
        }

        @Test
        void nullUser() {
            service.refundOne(null, TODAY);
            verifyNoInteractions(repository);
        }

        @Test
        void dbError() {
            when(repository.refund(any(), any())).thenThrow(new DataAccessResourceFailureException("x"));
            assertDoesNotThrow(() -> service.refundOne(UUID.randomUUID(), TODAY));
        }
    }
}
