package com.kizuna.features.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.TutorState;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ResourceNotFoundException;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.entity.*;
import com.kizuna.features.payment.repository.MembershipTutorRepository;
import com.kizuna.features.payment.repository.PaymentTransactionRepository;
import com.kizuna.features.payment.repository.TutorMembershipRepository;
import com.kizuna.features.payment.service.MembershipExpiryService;
import com.kizuna.features.payment.service.MembershipViewMapper;
import com.kizuna.features.payment.service.PaymentMessages;
import com.kizuna.features.payment.service.VnpayGatewayClient;
import com.kizuna.features.payment.service.impl.TutorMembershipMonitorServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của TutorMembershipMonitorService (Manager xem hội viên của gia sư). */
@SuppressWarnings("unchecked")
class TutorMembershipMonitorServiceUnitTest {


    TutorMembershipRepository membershipRepository;
    MembershipTutorRepository tutorRepository;
    PaymentTransactionRepository transactionRepository;
    MembershipExpiryService expiryService;
    TutorMembershipMonitorServiceImpl service;
    final LocalDate today = LocalDate.now(VnpayGatewayClient.VIETNAM);
    final MembershipPlan plan = MembershipPlan.builder().planId(UUID.randomUUID()).planName("Gói 1 tháng")
            .durationMonths(1).price(new BigDecimal("199000.00")).isActive(true).build();
    User user;
    Tutor tutor;

    @BeforeEach
    void setUp() {
        membershipRepository = mock(TutorMembershipRepository.class);
        tutorRepository = mock(MembershipTutorRepository.class);
        transactionRepository = mock(PaymentTransactionRepository.class);
        expiryService = mock(MembershipExpiryService.class);
        service = new TutorMembershipMonitorServiceImpl(membershipRepository, tutorRepository, transactionRepository, expiryService,
                new MembershipViewMapper(new ObjectMapper(), PaymentTestData.properties("")));
        user = User.builder().userId(UUID.randomUUID()).email("gs@kizuna.test").fullName("Gia sư A").phone("0905000111").build();
        tutor = Tutor.builder().tutorId(UUID.randomUUID()).user(user).tutorState(TutorState.ACTIVE_PAID).build();
        when(tutorRepository.findWithUserByTutorId(tutor.getTutorId())).thenReturn(Optional.of(tutor));
    }

    TutorMembership membership(TutorMembershipState status, LocalDate start, LocalDate end) {
        return TutorMembership.builder().membershipId(UUID.randomUUID()).tutor(tutor).plan(plan).status(status)
                .startDate(start).endDate(end).amount(new BigDecimal("199000.00"))
                .createdAt(OffsetDateTime.now(VnpayGatewayClient.VIETNAM)).build();
    }

    void page(TutorMembership... rows) {
        List<TutorMembership> list = List.of(rows);
        when(membershipRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenAnswer(inv -> new PageImpl<>(list, inv.getArgument(1), list.size()));
    }

    PaymentTransaction tx(PaymentTransactionStatus status, OffsetDateTime at) {
        return PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan)
                .amount(new BigDecimal("199000")).status(status).transactionTime(at).build();
    }

    @Nested
    class ListMemberships {

        @Test
        void runningRow() {
            page(membership(TutorMembershipState.ACTIVE, today.minusDays(5), today.plusDays(20)));
            MembershipViews.TutorMembershipRowView row = service.listMemberships("", null, null, 0, 10).items().get(0);
            assertEquals("Gia sư A", row.tutorName());
            assertEquals("Gói 1 tháng", row.planName());
            assertEquals("ACTIVE", row.status());
            assertEquals(today.plusDays(20), row.expiresOn());
        }

        @Test
        void renewedRow() {
            TutorMembership renewal = membership(TutorMembershipState.ACTIVE, today.plusDays(10), today.plusDays(40));
            TutorMembership current = membership(TutorMembershipState.ACTIVE, today.minusDays(20), today.plusDays(9));
            page(renewal);
            when(membershipRepository.findCurrentOf(any(), eq(TutorMembershipState.ACTIVE), eq(today))).thenReturn(List.of(current));
            assertTrue(service.listMemberships(null, null, null, 0, 10).items().get(0).statusLabel().startsWith("Đang hiệu lực, đã gia hạn đến"));
        }

        @Test
        void expiredRow() {
            page(membership(TutorMembershipState.ACTIVE, today.minusMonths(1), today.minusDays(1)));
            assertEquals("EXPIRED", service.listMemberships(null, null, "expired", 0, 10).items().get(0).status());
        }

        @Test
        void pageNormalised() {
            page();
            service.listMemberships(null, null, null, -3, 500);
            ArgumentCaptor<Pageable> c = ArgumentCaptor.forClass(Pageable.class);
            verify(membershipRepository).findAll(any(Specification.class), c.capture());
            assertEquals(0, c.getValue().getPageNumber());
            assertEquals(50, c.getValue().getPageSize());
        }

        @Test
        void keywordTooLong() {
            assertEquals("Từ khóa tìm kiếm tối đa 100 ký tự.", assertThrows(BadRequestException.class,
                    () -> service.listMemberships("k".repeat(101), null, null, 0, 10)).getMessage());
        }

        @Test
        void badFilters() {
            assertEquals("Bộ lọc gói không hợp lệ.", assertThrows(BadRequestException.class,
                    () -> service.listMemberships(null, "abc", null, 0, 10)).getMessage());
            assertEquals("Bộ lọc trạng thái không hợp lệ.", assertThrows(BadRequestException.class,
                    () -> service.listMemberships(null, null, "PAID", 0, 10)).getMessage());
        }
    }

    @Nested
    class GetDetail {

        @Test
        void detail() {
            when(membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutor.getTutorId()))
                    .thenReturn(List.of(membership(TutorMembershipState.ACTIVE, today.minusDays(5), today.plusDays(20))));
            when(transactionRepository.findByUserUserIdAndPlanIsNotNullOrderByTransactionTimeDesc(user.getUserId()))
                    .thenReturn(List.of(tx(PaymentTransactionStatus.SUCCESS, OffsetDateTime.now().minusDays(5))));
            MembershipViews.TutorMembershipDetailView v = service.getDetail(tutor.getTutorId().toString());
            assertEquals("0905000111", v.tutor().phone());
            assertEquals("Đang hoạt động", v.tutor().tutorStateLabel());
            assertEquals(1, v.memberships().size());
            assertEquals(1, v.payments().size());
            assertEquals(today.plusDays(20), v.expiresOn());
            verify(expiryService).refresh(tutor.getTutorId(), today);
        }

        @Test
        void continuedHidden() {
            when(transactionRepository.findByUserUserIdAndPlanIsNotNullOrderByTransactionTimeDesc(user.getUserId())).thenReturn(List.of(
                    tx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(1)),
                    tx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(3))));
            assertEquals(1, service.getDetail(tutor.getTutorId().toString()).payments().size());
        }

        @Test
        void empty() {
            MembershipViews.TutorMembershipDetailView v = service.getDetail(tutor.getTutorId().toString());
            assertNull(v.expiresOn());
            assertTrue(v.memberships().isEmpty());
            assertTrue(v.payments().isEmpty());
        }

        @Test
        void paymentsFail() {
            when(transactionRepository.findByUserUserIdAndPlanIsNotNullOrderByTransactionTimeDesc(any())).thenThrow(new RuntimeException("DB"));
            MembershipViews.TutorMembershipDetailView v = service.getDetail(tutor.getTutorId().toString());
            assertTrue(v.paymentsUnavailable());
            assertNull(v.payments());
        }

        @Test
        void unknown() {
            assertEquals(PaymentMessages.TUTOR_NOT_FOUND, assertThrows(ResourceNotFoundException.class,
                    () -> service.getDetail(UUID.randomUUID().toString())).getMessage());
            assertThrows(ResourceNotFoundException.class, () -> service.getDetail("abc"));
            verifyNoInteractions(expiryService);
        }
    }
}
