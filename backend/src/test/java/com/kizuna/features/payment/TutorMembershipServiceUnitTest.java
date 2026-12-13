package com.kizuna.features.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.TutorState;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.exception.ResourceNotFoundException;
import com.kizuna.core.exception.ServiceUnavailableException;
import com.kizuna.features.payment.config.VnpayProperties;
import com.kizuna.features.payment.dto.response.MembershipViews;
import com.kizuna.features.payment.entity.*;
import com.kizuna.features.payment.repository.MembershipPlanRepository;
import com.kizuna.features.payment.repository.MembershipTutorRepository;
import com.kizuna.features.payment.repository.PaymentTransactionRepository;
import com.kizuna.features.payment.repository.TutorMembershipRepository;
import com.kizuna.features.payment.service.*;
import com.kizuna.features.payment.service.impl.TutorMembershipServiceImpl;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của TutorMembershipService (FE-09 gói hội viên của gia sư, VNPay). */
class TutorMembershipServiceUnitTest {

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));

    MembershipPlanRepository planRepository;
    PaymentTransactionRepository transactionRepository;
    TutorMembershipRepository membershipRepository;
    MembershipTutorRepository tutorRepository;
    MembershipExpiryService expiryService;
    PaymentResultProcessor processor;
    VnpayGatewayClient gateway;
    VnpaySigner signer;
    PaymentAudit audit;
    VnpayProperties properties = PaymentTestData.properties(PaymentTestData.SECRET);
    User user;
    Tutor tutor;

    @BeforeEach
    void setUp() {
        planRepository = mock(MembershipPlanRepository.class);
        transactionRepository = mock(PaymentTransactionRepository.class);
        membershipRepository = mock(TutorMembershipRepository.class);
        tutorRepository = mock(MembershipTutorRepository.class);
        expiryService = mock(MembershipExpiryService.class);
        processor = mock(PaymentResultProcessor.class);
        gateway = mock(VnpayGatewayClient.class);
        signer = mock(VnpaySigner.class);
        audit = mock(PaymentAudit.class);
        user = User.builder().userId(UUID.randomUUID()).email("gs@kizuna.test").fullName("Gia sư A").build();
        tutor = Tutor.builder().tutorId(UUID.randomUUID()).user(user).verificationStatus(TutorVerificationStatus.APPROVED)
                .tutorState(TutorState.APPROVED_UNPAID).membershipStatus(TutorMembershipStatus.FREE).build();
        when(tutorRepository.findWithUserByUserId(user.getUserId())).thenReturn(Optional.of(tutor));
        when(transactionRepository.save(any())).thenAnswer(inv -> {
            PaymentTransaction tx = inv.getArgument(0);
            tx.setTransactionId(UUID.randomUUID());
            return tx;
        });
        when(gateway.paymentParams(any(), any())).thenReturn(Map.of("vnp_TxnRef", "x"));
        when(gateway.buildPaymentUrl(any())).thenReturn("https://pay.test/vpcpay.html?x");
        when(membershipRepository.findFirstByTransactionRef(any())).thenReturn(Optional.empty());
    }

    TutorMembershipServiceImpl service(VnpayProperties props) {
        return new TutorMembershipServiceImpl(planRepository, transactionRepository, membershipRepository, tutorRepository,
                expiryService, processor, gateway, signer, props, new MembershipViewMapper(new ObjectMapper(), props), audit);
    }

    TutorMembershipServiceImpl service() {
        return service(properties);
    }

    static MembershipPlan plan(int months, boolean active) {
        return MembershipPlan.builder().planId(UUID.randomUUID()).planName("Gói " + months + " tháng").durationMonths(months)
                .price(new BigDecimal("199000.00")).isActive(active).featuresJson("[\"Mở khóa phòng học\"]").build();
    }

    MembershipPlan storedPlan(int months, boolean active) {
        MembershipPlan p = plan(months, active);
        when(planRepository.findById(p.getPlanId())).thenReturn(Optional.of(p));
        return p;
    }

    static TutorMembership membership(MembershipPlan p, TutorMembershipState status, LocalDate start, LocalDate end) {
        return TutorMembership.builder().membershipId(UUID.randomUUID()).plan(p).status(status).startDate(start).endDate(end)
                .amount(new BigDecimal("199000")).build();
    }

    void owns(TutorMembership... ms) {
        when(membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutor.getTutorId())).thenReturn(List.of(ms));
    }

    PaymentTransaction ownTx(PaymentTransactionStatus status, OffsetDateTime at) {
        PaymentTransaction tx = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan(1, true))
                .amount(new BigDecimal("199000")).status(status).transactionTime(at).build();
        when(transactionRepository.findWithDetailsById(tx.getTransactionId())).thenReturn(Optional.of(tx));
        return tx;
    }

    void historyPage(PaymentTransaction... txs) {
        when(transactionRepository.findHistoryByUser(eq(user.getUserId()), any())).thenReturn(new PageImpl<>(List.of(txs)));
    }

    void gatewayDown() {
        when(gateway.queryTransaction(any(), any())).thenThrow(new ServiceUnavailableException(PaymentMessages.MSG37_GATEWAY_UNAVAILABLE));
    }

    // =====================================================================================

    @Nested
    class HasActiveMembership {

        @Test
        void active() {
            when(membershipRepository.countValidOn(tutor.getTutorId(), TutorMembershipState.ACTIVE, TODAY)).thenReturn(1L);
            assertTrue(service().hasActiveMembership(tutor.getTutorId(), TODAY));
        }

        @Test
        void stacked() {
            when(membershipRepository.countValidOn(tutor.getTutorId(), TutorMembershipState.ACTIVE, TODAY)).thenReturn(2L);
            assertTrue(service().hasActiveMembership(tutor.getTutorId(), TODAY));
        }

        @Test
        void none() {
            assertFalse(service().hasActiveMembership(tutor.getTutorId(), TODAY));
        }

        @Test
        void queryArguments() {
            LocalDate d = LocalDate.of(2026, 12, 13);
            service().hasActiveMembership(tutor.getTutorId(), d);
            verify(membershipRepository).countValidOn(tutor.getTutorId(), TutorMembershipState.ACTIVE, d);
        }

        @Test
        void unknownTutor() {
            assertFalse(service().hasActiveMembership(UUID.randomUUID(), TODAY));
        }
    }

    @Nested
    class ActiveMembershipEndDate {

        @Test
        void single() {
            owns(membership(plan(1, true), TutorMembershipState.ACTIVE, TODAY.minusDays(10), TODAY.plusDays(20)));
            assertEquals(Optional.of(TODAY.plusDays(20)), service().activeMembershipEndDate(tutor.getTutorId(), TODAY));
        }

        @Test
        void stacked() {
            owns(membership(plan(1, true), TutorMembershipState.ACTIVE, TODAY.plusDays(21), TODAY.plusDays(51)),
                    membership(plan(1, true), TutorMembershipState.ACTIVE, TODAY.minusDays(10), TODAY.plusDays(20)));
            assertEquals(Optional.of(TODAY.plusDays(51)), service().activeMembershipEndDate(tutor.getTutorId(), TODAY));
        }

        @Test
        void endsToday() {
            owns(membership(plan(1, true), TutorMembershipState.ACTIVE, TODAY.minusMonths(1), TODAY));
            assertEquals(Optional.of(TODAY), service().activeMembershipEndDate(tutor.getTutorId(), TODAY));
        }

        @Test
        void endedYesterday() {
            owns(membership(plan(1, true), TutorMembershipState.ACTIVE, TODAY.minusMonths(1), TODAY.minusDays(1)));
            assertTrue(service().activeMembershipEndDate(tutor.getTutorId(), TODAY).isEmpty());
        }

        @Test
        void expiredStatus() {
            owns(membership(plan(1, true), TutorMembershipState.EXPIRED, TODAY.minusDays(5), TODAY.plusDays(5)));
            assertTrue(service().activeMembershipEndDate(tutor.getTutorId(), TODAY).isEmpty());
        }
    }

    @Nested
    class ListPlans {

        @Test
        void twoPlans() {
            when(planRepository.findByIsActiveTrueOrderByDurationMonthsAscPriceAsc()).thenReturn(List.of(plan(1, true), plan(3, true)));
            List<MembershipViews.PlanView> plans = service().listPlans();
            assertEquals(List.of("Gói 1 tháng", "Gói 3 tháng"), plans.stream().map(MembershipViews.PlanView::planName).toList());
        }

        @Test
        void price() {
            when(planRepository.findByIsActiveTrueOrderByDurationMonthsAscPriceAsc()).thenReturn(List.of(plan(1, true)));
            assertEquals(199_000L, service().listPlans().get(0).price());
        }

        @Test
        void benefits() {
            when(planRepository.findByIsActiveTrueOrderByDurationMonthsAscPriceAsc()).thenReturn(List.of(plan(1, true)));
            assertEquals(List.of("Mở khóa phòng học"), service().listPlans().get(0).benefits());
        }

        @Test
        void none() {
            assertTrue(service().listPlans().isEmpty());
        }

        @Test
        void brokenBenefits() {
            MembershipPlan p = plan(1, true);
            p.setFeaturesJson("{khong-hop-le");
            when(planRepository.findByIsActiveTrueOrderByDurationMonthsAscPriceAsc()).thenReturn(List.of(p));
            assertTrue(service().listPlans().get(0).benefits().isEmpty());
        }
    }

    @Nested
    class GetMyMembership {

        @Test
        void current() {
            MembershipPlan p = plan(3, true);
            owns(membership(p, TutorMembershipState.ACTIVE, TODAY.minusDays(1), TODAY.plusMonths(3)));
            MembershipViews.MyMembershipView v = service().getMyMembership(user);
            assertTrue(v.eligible());
            assertNotNull(v.current());
            assertEquals(3, v.ownedDurationMonths());
            assertEquals(p.getPlanId(), v.ownedPlanId());
        }

        @Test
        void upcoming() {
            owns(membership(plan(1, true), TutorMembershipState.ACTIVE, TODAY.plusDays(21), TODAY.plusDays(51)),
                    membership(plan(1, true), TutorMembershipState.ACTIVE, TODAY.minusDays(10), TODAY.plusDays(20)));
            MembershipViews.MyMembershipView v = service().getMyMembership(user);
            assertEquals(1, v.upcoming().size());
            assertEquals(TODAY.plusDays(51), v.expiresOn());
        }

        @Test
        void notApproved() {
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            MembershipViews.MyMembershipView v = service().getMyMembership(user);
            assertFalse(v.eligible());
            assertEquals(PaymentMessages.MSG34_NOT_APPROVED, v.ineligibleReason());
        }

        @Test
        void refreshesExpired() {
            owns(membership(plan(1, true), TutorMembershipState.ACTIVE, TODAY.minusMonths(1), TODAY.minusDays(1)));
            service().getMyMembership(user);
            verify(expiryService).refresh(tutor.getTutorId(), TODAY);
            verify(membershipRepository, times(2)).findByTutorTutorIdOrderByStartDateDesc(tutor.getTutorId());
        }

        @Test
        void neverBought() {
            MembershipViews.MyMembershipView v = service().getMyMembership(user);
            assertNull(v.current());
            assertTrue(v.history().isEmpty());
            verifyNoInteractions(expiryService);
        }

        @Test
        void noTutor() {
            User other = User.builder().userId(UUID.randomUUID()).build();
            assertEquals(PaymentMessages.TUTOR_PROFILE_MISSING,
                    assertThrows(ResourceNotFoundException.class, () -> service().getMyMembership(other)).getMessage());
        }
    }

    @Nested
    class CreatePayment {

        @Test
        void creates() {
            MembershipPlan p = storedPlan(1, true);
            MembershipViews.PaymentCreatedView v = service().createPayment(user, p.getPlanId().toString(), "127.0.0.1");
            ArgumentCaptor<PaymentTransaction> c = ArgumentCaptor.forClass(PaymentTransaction.class);
            verify(transactionRepository).save(c.capture());
            assertEquals(PaymentTransactionStatus.PENDING, c.getValue().getStatus());
            assertEquals(199_000L, v.amount());
            assertEquals("https://pay.test/vpcpay.html?x", v.paymentUrl());
            assertEquals(c.getValue().getTransactionTime().plusMinutes(15), v.expiresAt());
            verify(audit).log(eq(v.transactionId()), eq(PaymentLogWriter.TYPE_CREATE), any(), any(), isNull());
        }

        @Test
        void upgrade() {
            owns(membership(plan(1, true), TutorMembershipState.ACTIVE, TODAY.minusDays(1), TODAY.plusMonths(1)));
            MembershipPlan longer = storedPlan(6, true);
            service().createPayment(user, longer.getPlanId().toString(), null);
            verify(transactionRepository).save(any());
        }

        @Test
        void sameTier() {
            owns(membership(plan(3, true), TutorMembershipState.ACTIVE, TODAY.minusDays(1), TODAY.plusMonths(3)));
            MembershipPlan same = storedPlan(3, true);
            assertEquals(PaymentMessages.PLAN_NOT_UPGRADE, assertThrows(ConflictException.class,
                    () -> service().createPayment(user, same.getPlanId().toString(), null)).getMessage());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void inactivePlan() {
            MembershipPlan p = storedPlan(1, false);
            assertEquals(PaymentMessages.MSG35_PLAN_INACTIVE, assertThrows(ConflictException.class,
                    () -> service().createPayment(user, p.getPlanId().toString(), null)).getMessage());
        }

        @Test
        void notApproved() {
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            assertEquals(PaymentMessages.MSG34_NOT_APPROVED, assertThrows(ConflictException.class,
                    () -> service().createPayment(user, UUID.randomUUID().toString(), null)).getMessage());
        }

        @Test
        void unknownPlan() {
            assertEquals(PaymentMessages.PLAN_NOT_FOUND, assertThrows(ResourceNotFoundException.class,
                    () -> service().createPayment(user, "khong-phai-uuid", null)).getMessage());
            assertThrows(ResourceNotFoundException.class, () -> service().createPayment(user, UUID.randomUUID().toString(), null));
        }

        @Test
        void gatewayNotConfigured() {
            assertEquals(PaymentMessages.MSG37_GATEWAY_UNAVAILABLE, assertThrows(ServiceUnavailableException.class,
                    () -> service(PaymentTestData.properties("")).createPayment(user, UUID.randomUUID().toString(), null)).getMessage());
        }
    }

    @Nested
    class HandleReturn {

        @Test
        void queriesThenProcesses() {
            PaymentTransaction tx = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now());
            GatewayResult queried = new GatewayResult(tx.getTxnRef(), "00", "00", "1", 19_900_000L, "NCB");
            when(signer.verify(any())).thenReturn(true);
            when(gateway.queryTransaction(any(), any())).thenReturn(new VnpayGatewayClient.QueryOutcome(true, 200, "00", "OK", queried, Map.of(), "{}"));
            MembershipViews.PaymentResultView v = service().handleReturn(user, Map.of("vnp_TxnRef", tx.getTxnRef()), null);
            verify(processor).process(queried);
            assertEquals(PaymentMessages.MSG33_PENDING, v.resultMessage());
        }

        @Test
        void success() {
            PaymentTransaction tx = ownTx(PaymentTransactionStatus.SUCCESS, OffsetDateTime.now());
            when(signer.verify(any())).thenReturn(true);
            when(membershipRepository.findFirstByTransactionRef(tx.getTransactionId().toString())).thenReturn(Optional.of(
                    membership(tx.getPlan(), TutorMembershipState.ACTIVE, LocalDate.of(2026, 12, 13), LocalDate.of(2027, 1, 13))));
            MembershipViews.PaymentResultView v = service().handleReturn(user, Map.of("vnp_TxnRef", tx.getTxnRef()), null);
            assertEquals("SUCCESS", v.status());
            assertTrue(v.resultMessage().contains("13/01/2027"));
            verifyNoInteractions(processor);
        }

        @Test
        void fallsBackToReturn() {
            PaymentTransaction tx = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now());
            when(signer.verify(any())).thenReturn(true);
            gatewayDown();
            service().handleReturn(user, Map.of("vnp_TxnRef", tx.getTxnRef(), "vnp_ResponseCode", "24",
                    "vnp_TransactionStatus", "02", "vnp_Amount", "19900000"), null);
            ArgumentCaptor<GatewayResult> c = ArgumentCaptor.forClass(GatewayResult.class);
            verify(processor).process(c.capture());
            assertEquals("24", c.getValue().responseCode());
        }

        @Test
        void staleShownFailed() {
            PaymentTransaction tx = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(20));
            when(signer.verify(any())).thenReturn(true);
            gatewayDown();
            MembershipViews.PaymentResultView v = service().handleReturn(user, Map.of("vnp_TxnRef", tx.getTxnRef()), null);
            assertEquals("FAILED", v.status());
            assertEquals(PaymentMessages.MSG32_FAILED, v.resultMessage());
        }

        @Test
        void badSignature() {
            assertEquals(PaymentMessages.INVALID_RESULT, assertThrows(BadRequestException.class,
                    () -> service().handleReturn(user, Map.of("vnp_TxnRef", "x"), null)).getMessage());
            verifyNoInteractions(processor);
        }

        @Test
        void otherTutor() {
            PaymentTransaction tx = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now());
            tx.setUser(User.builder().userId(UUID.randomUUID()).build());
            when(signer.verify(any())).thenReturn(true);
            assertThrows(ResourceNotFoundException.class, () -> service().handleReturn(user, Map.of("vnp_TxnRef", tx.getTxnRef()), null));
            verifyNoInteractions(processor);
        }
    }

    @Nested
    class ListMyPayments {

        Pageable requested() {
            ArgumentCaptor<Pageable> c = ArgumentCaptor.forClass(Pageable.class);
            verify(transactionRepository).findHistoryByUser(eq(user.getUserId()), c.capture());
            return c.getValue();
        }

        @Test
        void success() {
            historyPage(ownTx(PaymentTransactionStatus.SUCCESS, OffsetDateTime.now().minusDays(1)));
            MembershipViews.PaymentView row = service().listMyPayments(user, 0, 10).items().get(0);
            assertEquals("SUCCESS", row.status());
            assertEquals("Thành công", row.statusLabel());
            assertEquals(199_000L, row.amount());
            assertFalse(row.resumable());
        }

        @Test
        void freshPending() {
            historyPage(ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(2)));
            MembershipViews.PaymentView row = service().listMyPayments(user, 0, 10).items().get(0);
            assertEquals("Chờ thanh toán", row.statusLabel());
            assertTrue(row.resumable());
        }

        @Test
        void superseded() {
            MembershipPlan p = plan(1, true);
            PaymentTransaction newer = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(1));
            PaymentTransaction older = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(3));
            newer.setPlan(p);
            older.setPlan(p);
            historyPage(newer, older);
            List<MembershipViews.PaymentView> items = service().listMyPayments(user, 0, 10).items();
            assertTrue(items.get(0).resumable());
            assertEquals("Thất bại", items.get(1).statusLabel());
            assertEquals(PaymentTransactionStatus.PENDING, older.getStatus());
        }

        @Test
        void stale() {
            historyPage(ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(20)));
            MembershipViews.PaymentView row = service().listMyPayments(user, 0, 10).items().get(0);
            assertEquals("FAILED", row.status());
            assertFalse(row.resumable());
        }

        @Test
        void sizeCapped() {
            when(transactionRepository.findHistoryByUser(eq(user.getUserId()), any()))
                    .thenAnswer(inv -> new PageImpl<PaymentTransaction>(List.of(), inv.getArgument(1), 120));
            MembershipViews.PageView<MembershipViews.PaymentView> page = service().listMyPayments(user, 2, 100);
            assertEquals(50, requested().getPageSize());
            assertEquals(3, page.totalPages());
        }

        @Test
        void normalised() {
            when(transactionRepository.findHistoryByUser(eq(user.getUserId()), any()))
                    .thenAnswer(inv -> new PageImpl<PaymentTransaction>(List.of(), inv.getArgument(1), 0));
            assertTrue(service().listMyPayments(user, -1, 0).items().isEmpty());
            assertEquals(0, requested().getPageNumber());
            assertEquals(1, requested().getPageSize());
        }
    }

    @Nested
    class ResumePayment {

        @Test
        void createsNew() {
            PaymentTransaction old = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(3));
            when(planRepository.findById(old.getPlan().getPlanId())).thenReturn(Optional.of(old.getPlan()));
            gatewayDown();
            MembershipViews.PaymentCreatedView v = service().resumePayment(user, old.getTransactionId().toString(), null);
            assertNotEquals(old.getTransactionId(), v.transactionId());
            assertEquals(PaymentTransactionStatus.PENDING, old.getStatus());
        }

        @Test
        void paidMeanwhile() {
            PaymentTransaction old = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(3));
            GatewayResult paid = new GatewayResult(old.getTxnRef(), "00", "00", "7", 19_900_000L, "NCB");
            when(gateway.queryTransaction(any(), any())).thenReturn(new VnpayGatewayClient.QueryOutcome(true, 200, "00", "OK", paid, Map.of(), "{}"));
            when(processor.process(paid)).thenAnswer(inv -> {
                old.setStatus(PaymentTransactionStatus.SUCCESS);
                return PaymentResultProcessor.Outcome.ACTIVATED;
            });
            assertEquals(PaymentMessages.PAYMENT_ALREADY_FINISHED, assertThrows(ConflictException.class,
                    () -> service().resumePayment(user, old.getTransactionId().toString(), null)).getMessage());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void expired() {
            PaymentTransaction old = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(30));
            assertEquals(PaymentMessages.PAYMENT_EXPIRED, assertThrows(ConflictException.class,
                    () -> service().resumePayment(user, old.getTransactionId().toString(), null)).getMessage());
            verifyNoInteractions(gateway);
        }

        @Test
        void finished() {
            PaymentTransaction old = ownTx(PaymentTransactionStatus.FAILED, OffsetDateTime.now().minusMinutes(2));
            assertEquals(PaymentMessages.PAYMENT_ALREADY_FINISHED, assertThrows(ConflictException.class,
                    () -> service().resumePayment(user, old.getTransactionId().toString(), null)).getMessage());
        }

        @Test
        void superseded() {
            PaymentTransaction older = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now().minusMinutes(5));
            gatewayDown();
            when(transactionRepository.existsByUserUserIdAndPlanPlanIdAndTransactionTimeAfter(
                    user.getUserId(), older.getPlan().getPlanId(), older.getTransactionTime())).thenReturn(true);
            assertEquals(PaymentMessages.PAYMENT_SUPERSEDED, assertThrows(ConflictException.class,
                    () -> service().resumePayment(user, older.getTransactionId().toString(), null)).getMessage());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void notOwn() {
            PaymentTransaction other = ownTx(PaymentTransactionStatus.PENDING, OffsetDateTime.now());
            other.setUser(User.builder().userId(UUID.randomUUID()).build());
            assertEquals(PaymentMessages.TRANSACTION_NOT_FOUND, assertThrows(ResourceNotFoundException.class,
                    () -> service().resumePayment(user, other.getTransactionId().toString(), null)).getMessage());
            assertThrows(ResourceNotFoundException.class, () -> service().resumePayment(user, "khong-phai-ma", null));
            verifyNoInteractions(gateway, processor);
        }
    }
}
