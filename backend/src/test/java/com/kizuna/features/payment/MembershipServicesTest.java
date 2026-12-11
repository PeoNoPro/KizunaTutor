package com.kizuna.features.payment;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.TutorState;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.exception.ResourceNotFoundException;
import com.kizuna.core.exception.ServiceUnavailableException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.features.payment.config.VnpayProperties;
import com.kizuna.features.payment.dto.request.MembershipRequests;
import com.kizuna.features.payment.entity.MembershipPlan;
import com.kizuna.features.payment.entity.PaymentTransaction;
import com.kizuna.features.payment.entity.PaymentTransactionStatus;
import com.kizuna.features.payment.entity.TutorMembership;
import com.kizuna.features.payment.entity.TutorMembershipState;
import com.kizuna.features.payment.entity.TutorMembershipStatus;
import com.kizuna.features.payment.repository.MembershipPlanRepository;
import com.kizuna.features.payment.repository.MembershipTutorRepository;
import com.kizuna.features.payment.repository.PaymentTransactionRepository;
import com.kizuna.features.payment.repository.TutorMembershipRepository;
import com.kizuna.features.payment.service.*;
import com.kizuna.features.payment.service.impl.MembershipPlanManagerServiceImpl;
import com.kizuna.features.payment.service.impl.TutorMembershipServiceImpl;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Service FE-09: điều kiện mua gói (FR-002/003), trang kết quả (FR-005), hết hạn khi đọc (FR-013), cấu hình gói (FR-014–016).
 */
class MembershipServicesTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 4);

    static User user() {
        return User.builder().userId(UUID.randomUUID()).email("gs@kizuna.test").fullName("Gia sư A").build();
    }

    static Tutor tutor(User user, TutorVerificationStatus verification, TutorState state) {
        return Tutor.builder().tutorId(UUID.randomUUID()).user(user).verificationStatus(verification)
                .tutorState(state).membershipStatus(TutorMembershipStatus.FREE).build();
    }

    static MembershipPlan plan(boolean active) {
        return MembershipPlan.builder().planId(UUID.randomUUID()).planName("Gói 1 tháng").durationMonths(1)
                .price(new BigDecimal("199000.00")).isActive(active).featuresJson("[\"Mở khóa phòng học\"]").build();
    }

    @Nested
    class Expiry {
        TutorMembershipRepository membershipRepository = mock(TutorMembershipRepository.class);
        MembershipTutorRepository tutorRepository = mock(MembershipTutorRepository.class);
        MembershipExpiryService service = new MembershipExpiryService(membershipRepository, tutorRepository);
        Tutor tutor = tutor(user(), TutorVerificationStatus.APPROVED, TutorState.ACTIVE_PAID);

        @BeforeEach
        void setUp() {
            when(membershipRepository.existsByTutorTutorId(tutor.getTutorId())).thenReturn(true);
            when(tutorRepository.findWithUserByTutorId(tutor.getTutorId())).thenReturn(Optional.of(tutor));
            when(tutorRepository.findLockedByTutorId(tutor.getTutorId())).thenReturn(Optional.of(tutor));
            tutor.setMembershipStatus(TutorMembershipStatus.PREMIUM);
        }

        @Test
        void expiresEndedMembershipAndResetsTutorState() {
            TutorMembership ended = TutorMembership.builder().status(TutorMembershipState.ACTIVE)
                    .startDate(TODAY.minusMonths(1)).endDate(TODAY.minusDays(1)).build();
            when(membershipRepository.countEndedBefore(any(), eq(TutorMembershipState.ACTIVE), eq(TODAY))).thenReturn(1L);
            when(membershipRepository.countValidOn(any(), eq(TutorMembershipState.ACTIVE), eq(TODAY))).thenReturn(0L);
            when(membershipRepository.findEndedBefore(any(), any(), any())).thenReturn(List.of(ended));

            service.refresh(tutor.getTutorId(), TODAY);

            assertEquals(TutorMembershipState.EXPIRED, ended.getStatus());
            assertEquals(TutorState.APPROVED_UNPAID, tutor.getTutorState());
            assertEquals(TutorMembershipStatus.EXPIRED, tutor.getMembershipStatus());
        }

        @Test
        void tutorIsNotifiedOnceWhenLastMembershipExpires() {
            var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
            org.springframework.test.util.ReflectionTestUtils.setField(service, "notificationEvents", events);
            TutorMembership ended = TutorMembership.builder().status(TutorMembershipState.ACTIVE)
                    .startDate(TODAY.minusMonths(1)).endDate(TODAY.minusDays(1)).build();
            when(membershipRepository.countEndedBefore(any(), any(), any())).thenReturn(1L);
            when(membershipRepository.countValidOn(any(), any(), any())).thenReturn(0L);
            when(membershipRepository.findEndedBefore(any(), any(), any())).thenReturn(List.of(ended));

            service.refresh(tutor.getTutorId(), TODAY);

            verify(events).publish(eq("membership:" + tutor.getTutorId() + ":expired:" + TODAY.minusDays(1)), eq("PAYMENT"),
                    eq("Gói hội viên đã hết hạn"), anyString(), eq("/tutor/membership"), eq(List.of(tutor.getUser().getUserId())));
        }

        @Test
        void noExpiryNotificationWhenStackedMembershipStillValid() {
            var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
            org.springframework.test.util.ReflectionTestUtils.setField(service, "notificationEvents", events);
            TutorMembership ended = TutorMembership.builder().status(TutorMembershipState.ACTIVE)
                    .startDate(TODAY.minusMonths(1)).endDate(TODAY.minusDays(1)).build();
            when(membershipRepository.countEndedBefore(any(), any(), any())).thenReturn(1L);
            when(membershipRepository.countValidOn(any(), any(), any())).thenReturn(1L);
            when(membershipRepository.findEndedBefore(any(), any(), any())).thenReturn(List.of(ended));

            service.refresh(tutor.getTutorId(), TODAY);

            verifyNoInteractions(events);
        }

        @Test
        void keepsActiveWhenStackedMembershipStillValid() {
            TutorMembership ended = TutorMembership.builder().status(TutorMembershipState.ACTIVE)
                    .startDate(TODAY.minusMonths(1)).endDate(TODAY.minusDays(1)).build();
            when(membershipRepository.countEndedBefore(any(), any(), any())).thenReturn(1L);
            when(membershipRepository.countValidOn(any(), any(), any())).thenReturn(1L);
            when(membershipRepository.findEndedBefore(any(), any(), any())).thenReturn(List.of(ended));

            service.refresh(tutor.getTutorId(), TODAY);

            assertEquals(TutorMembershipState.EXPIRED, ended.getStatus());
            assertEquals(TutorState.ACTIVE_PAID, tutor.getTutorState());
            assertEquals(TutorMembershipStatus.PREMIUM, tutor.getMembershipStatus());
        }

        @Test
        void tutorWithoutMembershipIsUntouched() {
            when(membershipRepository.existsByTutorTutorId(tutor.getTutorId())).thenReturn(false);
            service.refresh(tutor.getTutorId(), TODAY);
            verify(tutorRepository, never()).findLockedByTutorId(any());
            assertEquals(TutorState.ACTIVE_PAID, tutor.getTutorState());
        }

        TutorMembership membership(TutorMembershipState status, LocalDate end) {
            return TutorMembership.builder().status(status).startDate(end.minusMonths(1)).endDate(end).build();
        }

        @Test
        void needsRefreshOnlyWhenSomethingWouldChange() {
            // Gói còn hạn, gia sư đang hoạt động: không cần cập nhật (trang chỉ tải 2 câu truy vấn)
            assertFalse(MembershipExpiryService.needsRefresh(tutor,
                    List.of(membership(TutorMembershipState.ACTIVE, TODAY.plusDays(5))), TODAY));
            // Gói ACTIVE đã qua ngày kết thúc: cần cập nhật
            assertTrue(MembershipExpiryService.needsRefresh(tutor,
                    List.of(membership(TutorMembershipState.ACTIVE, TODAY.minusDays(1))), TODAY));
            // Ngày kết thúc là hôm nay vẫn còn hiệu lực
            assertFalse(MembershipExpiryService.needsRefresh(tutor,
                    List.of(membership(TutorMembershipState.ACTIVE, TODAY)), TODAY));
            // Chưa từng có gói: không đụng tới (giống refresh)
            assertFalse(MembershipExpiryService.needsRefresh(tutor, List.of(), TODAY));
        }

        @Test
        void needsRefreshWhenNoValidMembershipButTutorStateIsStale() {
            List<TutorMembership> onlyExpired = List.of(membership(TutorMembershipState.EXPIRED, TODAY.minusDays(10)));
            // Trạng thái gia sư vẫn là đang trả phí: cần đưa về hết hạn
            assertTrue(MembershipExpiryService.needsRefresh(tutor, onlyExpired, TODAY));

            tutor.setTutorState(TutorState.APPROVED_UNPAID);
            tutor.setMembershipStatus(TutorMembershipStatus.EXPIRED);
            assertFalse(MembershipExpiryService.needsRefresh(tutor, onlyExpired, TODAY));
        }
    }

    @Nested
    class TutorPurchase {
        MembershipPlanRepository planRepository = mock(MembershipPlanRepository.class);
        PaymentTransactionRepository transactionRepository = mock(PaymentTransactionRepository.class);
        TutorMembershipRepository membershipRepository = mock(TutorMembershipRepository.class);
        MembershipTutorRepository tutorRepository = mock(MembershipTutorRepository.class);
        PaymentResultProcessor processor = mock(PaymentResultProcessor.class);
        VnpayGatewayClient gatewayClient = mock(VnpayGatewayClient.class);
        VnpaySigner signer = mock(VnpaySigner.class);
        PaymentAudit audit = mock(PaymentAudit.class);
        VnpayProperties properties = VnpaySignerTest.properties(VnpaySignerTest.SECRET);
        User user = user();

        TutorMembershipServiceImpl service(VnpayProperties props) {
            return new TutorMembershipServiceImpl(planRepository, transactionRepository, membershipRepository, tutorRepository,
                    mock(MembershipExpiryService.class), processor, gatewayClient, signer, props,
                    new MembershipViewMapper(new ObjectMapper(), props), audit);
        }

        @Test
        void createsPendingTransactionWithPlanPriceAndReturnsGatewayUrl() {
            MembershipPlan plan = plan(true);
            when(tutorRepository.findWithUserByUserId(user.getUserId()))
                    .thenReturn(Optional.of(tutor(user, TutorVerificationStatus.APPROVED, TutorState.APPROVED_UNPAID)));
            when(planRepository.findById(plan.getPlanId())).thenReturn(Optional.of(plan));
            when(transactionRepository.save(any())).thenAnswer(inv -> {
                PaymentTransaction tx = inv.getArgument(0);
                tx.setTransactionId(UUID.randomUUID());
                return tx;
            });
            when(gatewayClient.paymentParams(any(), any())).thenReturn(Map.of("vnp_TxnRef", "x"));
            when(gatewayClient.buildPaymentUrl(any())).thenReturn("https://pay.test/vpcpay.html?x");

            var created = service(properties).createPayment(user, plan.getPlanId().toString(), "127.0.0.1");

            ArgumentCaptor<PaymentTransaction> saved = ArgumentCaptor.forClass(PaymentTransaction.class);
            verify(transactionRepository).save(saved.capture());
            assertEquals(PaymentTransactionStatus.PENDING, saved.getValue().getStatus());
            assertEquals(new BigDecimal("199000.00"), saved.getValue().getAmount());
            assertEquals(199_000L, created.amount());
            assertEquals("https://pay.test/vpcpay.html?x", created.paymentUrl());
        }

        @Test
        void rejectsUnapprovedTutor() {
            when(tutorRepository.findWithUserByUserId(user.getUserId()))
                    .thenReturn(Optional.of(tutor(user, TutorVerificationStatus.PENDING, TutorState.PENDING_VERIFICATION)));
            ConflictException e = assertThrows(ConflictException.class,
                    () -> service(properties).createPayment(user, UUID.randomUUID().toString(), null));
            assertEquals(PaymentMessages.MSG34_NOT_APPROVED, e.getMessage());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void rejectsInactivePlanAndUnknownPlan() {
            MembershipPlan plan = plan(false);
            when(tutorRepository.findWithUserByUserId(user.getUserId()))
                    .thenReturn(Optional.of(tutor(user, TutorVerificationStatus.APPROVED, TutorState.APPROVED_UNPAID)));
            when(planRepository.findById(plan.getPlanId())).thenReturn(Optional.of(plan));

            assertEquals(PaymentMessages.MSG35_PLAN_INACTIVE, assertThrows(ConflictException.class,
                    () -> service(properties).createPayment(user, plan.getPlanId().toString(), null)).getMessage());
            assertThrows(ResourceNotFoundException.class,
                    () -> service(properties).createPayment(user, "khong-phai-uuid", null));
        }

        // ----- Chỉ cho nâng cấp: gói mua mới phải dài hơn gói đang còn hạn -----

        MembershipPlan planOf(int months) {
            return MembershipPlan.builder().planId(UUID.randomUUID()).planName("Gói " + months + " tháng")
                    .durationMonths(months).price(new BigDecimal("199000.00")).isActive(true).featuresJson("[]").build();
        }

        TutorMembership owning(MembershipPlan plan) {
            LocalDate now = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
            return TutorMembership.builder().plan(plan).status(TutorMembershipState.ACTIVE)
                    .startDate(now.minusDays(1)).endDate(now.plusMonths(plan.getDurationMonths())).build();
        }

        Tutor approvedTutor() {
            Tutor tutor = tutor(user, TutorVerificationStatus.APPROVED, TutorState.ACTIVE_PAID);
            when(tutorRepository.findWithUserByUserId(user.getUserId())).thenReturn(Optional.of(tutor));
            return tutor;
        }

        @Test
        void rejectsSameOrShorterPlanThanOwned() {
            Tutor tutor = approvedTutor();
            MembershipPlan owned = planOf(3);
            when(membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutor.getTutorId())).thenReturn(List.of(owning(owned)));
            MembershipPlan shorter = planOf(1);
            MembershipPlan same = planOf(3);
            when(planRepository.findById(shorter.getPlanId())).thenReturn(Optional.of(shorter));
            when(planRepository.findById(same.getPlanId())).thenReturn(Optional.of(same));

            assertEquals(PaymentMessages.PLAN_NOT_UPGRADE, assertThrows(ConflictException.class,
                    () -> service(properties).createPayment(user, shorter.getPlanId().toString(), null)).getMessage());
            assertEquals(PaymentMessages.PLAN_NOT_UPGRADE, assertThrows(ConflictException.class,
                    () -> service(properties).createPayment(user, same.getPlanId().toString(), null)).getMessage());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void myMembershipNamesTheOwnedPlanById() {
            // "Gói của bạn" phải theo mã gói: 2 gói cùng 3 tháng thì chỉ gói đã mua được gắn nhãn
            Tutor tutor = approvedTutor();
            MembershipPlan owned = planOf(3);
            when(membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutor.getTutorId())).thenReturn(List.of(owning(owned)));

            var mine = service(properties).getMyMembership(user);

            assertEquals(owned.getPlanId(), mine.ownedPlanId());
            assertEquals(3, mine.ownedDurationMonths());
        }

        @Test
        void allowsLongerPlanAsUpgrade() {
            Tutor tutor = approvedTutor();
            when(membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutor.getTutorId())).thenReturn(List.of(owning(planOf(1))));
            MembershipPlan longer = planOf(6);
            when(planRepository.findById(longer.getPlanId())).thenReturn(Optional.of(longer));
            when(transactionRepository.save(any())).thenAnswer(inv -> {
                PaymentTransaction tx = inv.getArgument(0);
                tx.setTransactionId(UUID.randomUUID());
                return tx;
            });
            when(gatewayClient.paymentParams(any(), any())).thenReturn(Map.of("vnp_TxnRef", "x"));
            when(gatewayClient.buildPaymentUrl(any())).thenReturn("https://pay.test/vpcpay.html?x");

            service(properties).createPayment(user, longer.getPlanId().toString(), null);

            verify(transactionRepository).save(any());
        }

        @Test
        void expiredMembershipDoesNotBlockAnyPlan() {
            Tutor tutor = approvedTutor();
            TutorMembership expired = owning(planOf(12));
            expired.setStatus(TutorMembershipState.EXPIRED);
            when(membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutor.getTutorId())).thenReturn(List.of(expired));
            MembershipPlan oneMonth = planOf(1);
            when(planRepository.findById(oneMonth.getPlanId())).thenReturn(Optional.of(oneMonth));
            when(transactionRepository.save(any())).thenAnswer(inv -> {
                PaymentTransaction tx = inv.getArgument(0);
                tx.setTransactionId(UUID.randomUUID());
                return tx;
            });
            when(gatewayClient.paymentParams(any(), any())).thenReturn(Map.of("vnp_TxnRef", "x"));
            when(gatewayClient.buildPaymentUrl(any())).thenReturn("https://pay.test/vpcpay.html?x");

            assertDoesNotThrow(() -> service(properties).createPayment(user, oneMonth.getPlanId().toString(), null));
        }

        // ----- API công khai cho feature khác (lớp học, bài đăng) -----

        @Test
        void hasActiveMembershipDelegatesToValidCount() {
            UUID tutorId = UUID.randomUUID();
            when(membershipRepository.countValidOn(tutorId, TutorMembershipState.ACTIVE, TODAY)).thenReturn(1L);
            assertTrue(service(properties).hasActiveMembership(tutorId, TODAY));
            when(membershipRepository.countValidOn(tutorId, TutorMembershipState.ACTIVE, TODAY)).thenReturn(0L);
            assertFalse(service(properties).hasActiveMembership(tutorId, TODAY));
        }

        @Test
        void activeMembershipEndDateIsLatestValidEndDate() {
            UUID tutorId = UUID.randomUUID();
            TutorMembership current = TutorMembership.builder().status(TutorMembershipState.ACTIVE)
                    .startDate(TODAY.minusDays(10)).endDate(TODAY.plusDays(20)).build();
            TutorMembership stacked = TutorMembership.builder().status(TutorMembershipState.ACTIVE)
                    .startDate(TODAY.plusDays(21)).endDate(TODAY.plusDays(51)).build();
            TutorMembership ended = TutorMembership.builder().status(TutorMembershipState.ACTIVE)
                    .startDate(TODAY.minusMonths(2)).endDate(TODAY.minusDays(1)).build();
            when(membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutorId)).thenReturn(List.of(stacked, current, ended));

            assertEquals(Optional.of(TODAY.plusDays(51)), service(properties).activeMembershipEndDate(tutorId, TODAY));

            when(membershipRepository.findByTutorTutorIdOrderByStartDateDesc(tutorId)).thenReturn(List.of(ended));
            assertEquals(Optional.empty(), service(properties).activeMembershipEndDate(tutorId, TODAY));
        }

        @Test
        void missingGatewayConfigurationReportsUnavailable() {
            VnpayProperties empty = VnpaySignerTest.properties("");
            assertEquals(PaymentMessages.MSG37_GATEWAY_UNAVAILABLE, assertThrows(ServiceUnavailableException.class,
                    () -> service(empty).createPayment(user, UUID.randomUUID().toString(), null)).getMessage());
        }

        @Test
        void returnWithInvalidSignatureIsRejectedWithoutChanges() {
            when(signer.verify(any())).thenReturn(false);
            assertEquals(PaymentMessages.INVALID_RESULT, assertThrows(BadRequestException.class,
                    () -> service(properties).handleReturn(user, Map.of("vnp_TxnRef", "x"), null)).getMessage());
            verifyNoInteractions(processor);
        }

        @Test
        void returnOfAnotherTutorsTransactionIsNotFound() {
            PaymentTransaction other = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user())
                    .plan(plan(true)).amount(BigDecimal.TEN).status(PaymentTransactionStatus.PENDING)
                    .transactionTime(OffsetDateTime.now()).build();
            when(signer.verify(any())).thenReturn(true);
            when(transactionRepository.findWithDetailsById(other.getTransactionId())).thenReturn(Optional.of(other));

            assertThrows(ResourceNotFoundException.class,
                    () -> service(properties).handleReturn(user, Map.of("vnp_TxnRef", other.getTxnRef()), null));
            verifyNoInteractions(processor);
        }

        @Test
        void pendingReturnUsesVerifiedGatewayQueryThenProcesses() {
            PaymentTransaction own = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user)
                    .plan(plan(true)).amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING)
                    .transactionTime(OffsetDateTime.now()).build();
            GatewayResult queried = new GatewayResult(own.getTxnRef(), "00", "00", "1", 19_900_000L, "NCB");
            when(signer.verify(any())).thenReturn(true);
            when(transactionRepository.findWithDetailsById(own.getTransactionId())).thenReturn(Optional.of(own));
            when(gatewayClient.queryTransaction(any(), any())).thenReturn(
                    new VnpayGatewayClient.QueryOutcome(true, 200, "00", "OK", queried, Map.of(), "{}"));
            when(membershipRepository.findFirstByTransactionRef(any())).thenReturn(Optional.empty());

            var view = service(properties).handleReturn(user,
                    Map.of("vnp_TxnRef", own.getTxnRef(), "vnp_ResponseCode", "00", "vnp_TransactionStatus", "00"), null);

            verify(processor).process(queried);
            assertEquals(PaymentMessages.MSG33_PENDING, view.resultMessage());
        }

        private PaymentTransaction ownPending(OffsetDateTime createdAt) {
            PaymentTransaction own = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user)
                    .plan(plan(true)).amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING)
                    .transactionTime(createdAt).build();
            when(transactionRepository.findWithDetailsById(own.getTransactionId())).thenReturn(Optional.of(own));
            when(membershipRepository.findFirstByTransactionRef(any())).thenReturn(Optional.empty());
            return own;
        }

        // ----- Tiếp tục thanh toán: VNPay không cho mở lại mã đơn đã mở → tạo giao dịch mới cùng gói -----

        private void freshPlanPurchase(MembershipPlan plan) {
            when(tutorRepository.findWithUserByUserId(user.getUserId()))
                    .thenReturn(Optional.of(tutor(user, TutorVerificationStatus.APPROVED, TutorState.APPROVED_UNPAID)));
            when(planRepository.findById(plan.getPlanId())).thenReturn(Optional.of(plan));
            when(transactionRepository.save(any())).thenAnswer(inv -> {
                PaymentTransaction tx = inv.getArgument(0);
                tx.setTransactionId(UUID.randomUUID());
                return tx;
            });
            when(gatewayClient.paymentParams(any(), any())).thenReturn(Map.of("vnp_TxnRef", "moi"));
            when(gatewayClient.buildPaymentUrl(any())).thenReturn("https://pay.test?moi");
        }

        @Test
        void resumeCreatesNewTransactionWithNewReferenceWhenOldStillPending() {
            PaymentTransaction fresh = ownPending(OffsetDateTime.now().minusMinutes(3));
            freshPlanPurchase(fresh.getPlan());
            when(gatewayClient.queryTransaction(any(), any()))
                    .thenThrow(new ServiceUnavailableException(PaymentMessages.MSG37_GATEWAY_UNAVAILABLE));

            var resumed = service(properties).resumePayment(user, fresh.getTransactionId().toString(), null);

            ArgumentCaptor<PaymentTransaction> saved = ArgumentCaptor.forClass(PaymentTransaction.class);
            verify(transactionRepository).save(saved.capture());
            assertNotEquals(fresh.getTransactionId(), resumed.transactionId());
            assertEquals(fresh.getPlan().getPlanId(), saved.getValue().getPlan().getPlanId());
            assertEquals(PaymentTransactionStatus.PENDING, saved.getValue().getStatus());
            assertEquals("https://pay.test?moi", resumed.paymentUrl());
            // Giao dịch cũ không bị đổi trạng thái: nếu vẫn được trả ở tab cũ thì vẫn ghi nhận được.
            assertEquals(PaymentTransactionStatus.PENDING, fresh.getStatus());
        }

        @Test
        void resumeOfOlderTransactionIsRejectedWhenPlanHasNewerOne() {
            PaymentTransaction older = ownPending(OffsetDateTime.now().minusMinutes(5));
            freshPlanPurchase(older.getPlan());
            when(gatewayClient.queryTransaction(any(), any()))
                    .thenThrow(new ServiceUnavailableException(PaymentMessages.MSG37_GATEWAY_UNAVAILABLE));
            when(transactionRepository.existsByUserUserIdAndPlanPlanIdAndTransactionTimeAfter(
                    user.getUserId(), older.getPlan().getPlanId(), older.getTransactionTime())).thenReturn(true);

            assertEquals(PaymentMessages.PAYMENT_SUPERSEDED, assertThrows(ConflictException.class,
                    () -> service(properties).resumePayment(user, older.getTransactionId().toString(), null)).getMessage());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void resumeProcessesVerifiedGatewayResultAndStopsWhenOldAlreadyFinished() {
            PaymentTransaction fresh = ownPending(OffsetDateTime.now().minusMinutes(3));
            GatewayResult queried = new GatewayResult(fresh.getTxnRef(), "00", "00", "7", 19_900_000L, "NCB");
            when(gatewayClient.queryTransaction(any(), any())).thenReturn(
                    new VnpayGatewayClient.QueryOutcome(true, 200, "00", "OK", queried, Map.of(), "{}"));
            when(processor.process(queried)).thenAnswer(inv -> {
                fresh.setStatus(PaymentTransactionStatus.SUCCESS);
                return PaymentResultProcessor.Outcome.ACTIVATED;
            });

            assertEquals(PaymentMessages.PAYMENT_ALREADY_FINISHED, assertThrows(ConflictException.class,
                    () -> service(properties).resumePayment(user, fresh.getTransactionId().toString(), null)).getMessage());
            verify(processor).process(queried);
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void resumeOfStaleTransactionIsRejected() {
            PaymentTransaction stale = ownPending(OffsetDateTime.now().minusMinutes(30));
            assertEquals(PaymentMessages.PAYMENT_EXPIRED, assertThrows(ConflictException.class,
                    () -> service(properties).resumePayment(user, stale.getTransactionId().toString(), null)).getMessage());
            verifyNoInteractions(gatewayClient);
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void onlyNewestTransactionOfAPlanIsResumable() {
            MembershipPlan plan = plan(true);
            OffsetDateTime now = OffsetDateTime.now();
            PaymentTransaction newer = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan)
                    .amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING).transactionTime(now.minusMinutes(1)).build();
            PaymentTransaction older = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan)
                    .amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING).transactionTime(now.minusMinutes(3)).build();
            when(transactionRepository.findHistoryByUser(eq(user.getUserId()), any()))
                    .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(newer, older)));

            var page = service(properties).listMyPayments(user, 0, 10);

            assertTrue(page.items().get(0).resumable());
            assertFalse(page.items().get(1).resumable());
            // 2026-12-12: giao dịch cũ đã bị thay bằng giao dịch mới (bấm "Tiếp tục thanh toán") hiển thị Thất bại ngay
            assertEquals("PENDING", page.items().get(0).status());
            assertEquals("FAILED", page.items().get(1).status());
            assertEquals("Thất bại", page.items().get(1).statusLabel());
            assertEquals(PaymentTransactionStatus.PENDING, older.getStatus(), "DB vẫn chờ để IPN muộn còn ghi nhận được");
        }

        @Test
        void supersededPendingOnLaterPageIsShownAsFailed() {
            MembershipPlan plan = plan(true);
            PaymentTransaction older = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan)
                    .amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING)
                    .transactionTime(OffsetDateTime.now().minusMinutes(2)).build();
            when(transactionRepository.findHistoryByUser(eq(user.getUserId()), any()))
                    .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(older)));
            when(transactionRepository.existsByUserUserIdAndPlanPlanIdAndTransactionTimeAfter(
                    user.getUserId(), plan.getPlanId(), older.getTransactionTime())).thenReturn(true);

            var item = service(properties).listMyPayments(user, 1, 1).items().get(0);

            assertEquals("FAILED", item.status());
            assertEquals("Thất bại", item.statusLabel());
            assertFalse(item.resumable());
        }

        @Test
        void returnOfSupersededPendingShowsFailedMessage() {
            PaymentTransaction own = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user)
                    .plan(plan(true)).amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING)
                    .transactionTime(OffsetDateTime.now().minusMinutes(1)).build();
            when(signer.verify(any())).thenReturn(true);
            when(transactionRepository.findWithDetailsById(own.getTransactionId())).thenReturn(Optional.of(own));
            when(gatewayClient.queryTransaction(any(), any()))
                    .thenThrow(new ServiceUnavailableException(PaymentMessages.MSG37_GATEWAY_UNAVAILABLE));
            when(membershipRepository.findFirstByTransactionRef(any())).thenReturn(Optional.empty());
            when(transactionRepository.existsByUserUserIdAndPlanPlanIdAndTransactionTimeAfter(
                    user.getUserId(), own.getPlan().getPlanId(), own.getTransactionTime())).thenReturn(true);

            var view = service(properties).handleReturn(user,
                    Map.of("vnp_TxnRef", own.getTxnRef(), "vnp_ResponseCode", "24", "vnp_TransactionStatus", "02"), null);

            assertEquals("FAILED", view.status());
            assertEquals("Thất bại", view.statusLabel());
            assertEquals(PaymentMessages.MSG32_FAILED, view.resultMessage());
        }

        @Test
        void pendingOlderThan15MinutesIsShownAsFailedButStaysPendingInDb() {
            PaymentTransaction old = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan(true))
                    .amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING)
                    .transactionTime(OffsetDateTime.now().minusMinutes(20)).build();
            PaymentTransaction fresh = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan(true))
                    .amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING)
                    .transactionTime(OffsetDateTime.now().minusMinutes(2)).build();
            when(transactionRepository.findHistoryByUser(eq(user.getUserId()), any()))
                    .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(fresh, old)));

            var page = service(properties).listMyPayments(user, 0, 10);

            assertEquals("PENDING", page.items().get(0).status());
            assertEquals("Chờ thanh toán", page.items().get(0).statusLabel());
            assertEquals("FAILED", page.items().get(1).status(), "màu đỏ như giao dịch thất bại");
            assertEquals("Thất bại", page.items().get(1).statusLabel());
            assertFalse(page.items().get(1).resumable());
            assertEquals(PaymentTransactionStatus.PENDING, old.getStatus(), "DB vẫn chờ để IPN muộn còn ghi nhận được");
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void pendingReturnFallsBackToSignedReturnWhenQueryUnavailable() {
            PaymentTransaction own = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user)
                    .plan(plan(true)).amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING)
                    .transactionTime(OffsetDateTime.now()).build();
            when(signer.verify(any())).thenReturn(true);
            when(transactionRepository.findWithDetailsById(own.getTransactionId())).thenReturn(Optional.of(own));
            when(gatewayClient.queryTransaction(any(), any()))
                    .thenThrow(new ServiceUnavailableException(PaymentMessages.MSG37_GATEWAY_UNAVAILABLE));
            when(membershipRepository.findFirstByTransactionRef(any())).thenReturn(Optional.empty());

            service(properties).handleReturn(user,
                    Map.of("vnp_TxnRef", own.getTxnRef(), "vnp_ResponseCode", "24", "vnp_TransactionStatus", "02",
                            "vnp_Amount", "19900000"), null);

            ArgumentCaptor<GatewayResult> used = ArgumentCaptor.forClass(GatewayResult.class);
            verify(processor).process(used.capture());
            assertEquals("24", used.getValue().responseCode());
        }

        // ----- REQ-16: tiếp tục thanh toán -----

        @Test
        void req16_resumeOfAnotherTutorsTransactionIsNotFoundAndNothingIsCreated() {
            PaymentTransaction other = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user())
                    .plan(plan(true)).amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING)
                    .transactionTime(OffsetDateTime.now()).build();
            when(transactionRepository.findWithDetailsById(other.getTransactionId())).thenReturn(Optional.of(other));

            assertEquals(PaymentMessages.TRANSACTION_NOT_FOUND, assertThrows(ResourceNotFoundException.class,
                    () -> service(properties).resumePayment(user, other.getTransactionId().toString(), null)).getMessage());
            verifyNoInteractions(gatewayClient, processor);
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void req16_resumeOfFinishedTransactionIsRejectedWithoutAskingGateway() {
            PaymentTransaction done = ownPending(OffsetDateTime.now().minusMinutes(2));
            done.setStatus(PaymentTransactionStatus.SUCCESS);

            // MSG-133 (đã có kết quả), không phải MSG-132 (hết hạn)
            assertEquals(PaymentMessages.PAYMENT_ALREADY_FINISHED, assertThrows(ConflictException.class,
                    () -> service(properties).resumePayment(user, done.getTransactionId().toString(), null)).getMessage());
            verifyNoInteractions(gatewayClient);
            verify(transactionRepository, never()).save(any());
        }

        @Test
        void resumeOfFailedTransactionSaysItAlreadyHasAResultEvenWhenOld() {
            PaymentTransaction failed = ownPending(OffsetDateTime.now().minusMinutes(30));
            failed.setStatus(PaymentTransactionStatus.FAILED);

            assertEquals(PaymentMessages.PAYMENT_ALREADY_FINISHED, assertThrows(ConflictException.class,
                    () -> service(properties).resumePayment(user, failed.getTransactionId().toString(), null)).getMessage());
            verifyNoInteractions(gatewayClient);
        }

        @Test
        void req16_resumeAsksGatewayBeforeCreatingTheNewTransaction() {
            PaymentTransaction fresh = ownPending(OffsetDateTime.now().minusMinutes(3));
            freshPlanPurchase(fresh.getPlan());
            GatewayResult stillPending = new GatewayResult(fresh.getTxnRef(), "00", "01", null, 19_900_000L, null);
            when(gatewayClient.queryTransaction(any(), any())).thenReturn(
                    new VnpayGatewayClient.QueryOutcome(true, 200, "00", "OK", stillPending, Map.of(), "{}"));
            when(processor.process(stillPending)).thenReturn(PaymentResultProcessor.Outcome.STILL_PENDING);

            var resumed = service(properties).resumePayment(user, fresh.getTransactionId().toString(), null);

            var order = inOrder(gatewayClient, transactionRepository);
            order.verify(gatewayClient).queryTransaction(eq(fresh), any());
            order.verify(transactionRepository).save(any());
            assertNotEquals(fresh.getTransactionId(), resumed.transactionId());
        }

        @Test
        void req16_resumeWithMalformedTransactionIdIsNotFound() {
            assertEquals(PaymentMessages.TRANSACTION_NOT_FOUND, assertThrows(ResourceNotFoundException.class,
                    () -> service(properties).resumePayment(user, "khong-phai-ma", null)).getMessage());
            verifyNoInteractions(gatewayClient);
        }

        // ----- REQ-17: lịch sử thanh toán phân trang -----

        @Test
        void req17_historyIsPagedNewestFirstAndPageSizeIsCappedAt50() {
            when(transactionRepository.findHistoryByUser(eq(user.getUserId()), any()))
                    .thenAnswer(inv -> new org.springframework.data.domain.PageImpl<PaymentTransaction>(
                            List.of(), inv.getArgument(1), 120));

            var page = service(properties).listMyPayments(user, 2, 100);

            ArgumentCaptor<org.springframework.data.domain.Pageable> pageable =
                    ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
            verify(transactionRepository).findHistoryByUser(eq(user.getUserId()), pageable.capture());
            assertEquals(2, pageable.getValue().getPageNumber());
            assertEquals(50, pageable.getValue().getPageSize());
            assertEquals(org.springframework.data.domain.Sort.Direction.DESC,
                    pageable.getValue().getSort().getOrderFor("transactionTime").getDirection());
            assertEquals(2, page.page());
            assertEquals(50, page.size());
            assertEquals(120, page.totalItems());
            assertEquals(3, page.totalPages());
        }

        @Test
        void req17_negativePageAndZeroSizeAreNormalised() {
            when(transactionRepository.findHistoryByUser(eq(user.getUserId()), any()))
                    .thenAnswer(inv -> new org.springframework.data.domain.PageImpl<PaymentTransaction>(
                            List.of(), inv.getArgument(1), 0));

            service(properties).listMyPayments(user, -1, 0);

            ArgumentCaptor<org.springframework.data.domain.Pageable> pageable =
                    ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
            verify(transactionRepository).findHistoryByUser(eq(user.getUserId()), pageable.capture());
            assertEquals(0, pageable.getValue().getPageNumber());
            assertEquals(1, pageable.getValue().getPageSize());
        }

        @Test
        void req17_pendingTransactionsOfDifferentPlansAreEachResumable() {
            OffsetDateTime now = OffsetDateTime.now();
            PaymentTransaction planA = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan(true))
                    .amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING).transactionTime(now.minusMinutes(1)).build();
            PaymentTransaction planB = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan(true))
                    .amount(new BigDecimal("199000")).status(PaymentTransactionStatus.PENDING).transactionTime(now.minusMinutes(2)).build();
            when(transactionRepository.findHistoryByUser(eq(user.getUserId()), any()))
                    .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(planA, planB)));

            var page = service(properties).listMyPayments(user, 0, 10);

            assertTrue(page.items().get(0).resumable());
            assertTrue(page.items().get(1).resumable());
        }
    }

    @Nested
    class PlanManager {
        MembershipPlanRepository planRepository = mock(MembershipPlanRepository.class);
        MembershipPlanManagerServiceImpl service = new MembershipPlanManagerServiceImpl(planRepository,
                new MembershipViewMapper(new ObjectMapper(), VnpaySignerTest.properties("")));

        @Test
        void createsPlanWithTrimmedBenefits() {
            when(planRepository.existsByPlanNameIgnoreCase("Gói 12 tháng")).thenReturn(false);
            when(planRepository.findById(any())).thenAnswer(inv -> Optional.of(MembershipPlan.builder()
                    .planId(inv.getArgument(0)).planName("Gói 12 tháng").durationMonths(12)
                    .price(new BigDecimal("1500000")).isActive(true).featuresJson("[\"A\",\"B\"]").build()));

            var view = service.createPlan(new MembershipRequests.CreatePlanRequest("  Gói 12 tháng ", 12, 1_500_000L,
                    List.of(" A ", "", "B"), null, null));

            verify(planRepository).insertPlan(any(), eq("Gói 12 tháng"), eq(12), eq(BigDecimal.valueOf(1_500_000L)),
                    eq("[\"A\",\"B\"]"));
            assertEquals(List.of("A", "B"), view.benefits());
            assertTrue(view.active());
        }

        @Test
        void rejectsDuplicateNamePriceOutOfRangeAndTooManyBenefits() {
            when(planRepository.existsByPlanNameIgnoreCase("Trùng")).thenReturn(true);
            assertThrows(ConflictException.class,
                    () -> service.createPlan(new MembershipRequests.CreatePlanRequest("Trùng", 1, 100_000L, List.of(), null, null)));
            assertEquals(PaymentMessages.MSG36_PRICE_RANGE, assertThrows(BadRequestException.class,
                    () -> service.createPlan(new MembershipRequests.CreatePlanRequest("Mới", 1, 0L, List.of(), null, null))).getMessage());
            assertThrows(BadRequestException.class,
                    () -> service.createPlan(new MembershipRequests.CreatePlanRequest("Mới", 1, 100_000_001L, List.of(), null, null)));
            List<String> tooMany = java.util.stream.IntStream.range(0, 21).mapToObj(i -> "Q" + i).toList();
            assertThrows(BadRequestException.class,
                    () -> service.createPlan(new MembershipRequests.CreatePlanRequest("Mới", 1, 100_000L, tooMany, null, null)));
            verify(planRepository, never()).insertPlan(any(), any(), anyInt(), any(), any());
        }

        @Test
        void deactivateOnlyWritesWhenStateChanges() {
            MembershipPlan existing = plan(false);
            when(planRepository.findById(existing.getPlanId())).thenReturn(Optional.of(existing));
            service.setActive(existing.getPlanId().toString(), false);
            verify(planRepository, never()).updateActive(any(), anyBoolean());
            service.setActive(existing.getPlanId().toString(), true);
            verify(planRepository).updateActive(existing.getPlanId(), true);
        }

        // ----- REQ-18: giá trị biên khi tạo / sửa gói -----

        private void insertSucceeds() {
            when(planRepository.findById(any())).thenAnswer(inv -> Optional.of(MembershipPlan.builder()
                    .planId(inv.getArgument(0)).planName("Gói").durationMonths(1)
                    .price(new BigDecimal("100000")).isActive(true).featuresJson("[]").build()));
        }

        private MembershipRequests.CreatePlanRequest create(String name, long price, List<String> benefits) {
            return new MembershipRequests.CreatePlanRequest(name, 1, price, benefits, null, null);
        }

        @Test
        void req18_nameOf100CharactersIsAcceptedAndWhitespaceIsCollapsed() {
            insertSucceeds();
            String name = "G".repeat(100);

            service.createPlan(create("  " + name + "  ", 100_000L, List.of()));
            service.createPlan(create("Gói   6    tháng", 100_000L, List.of()));

            verify(planRepository).insertPlan(any(), eq(name), eq(1), any(), any());
            verify(planRepository).insertPlan(any(), eq("Gói 6 tháng"), eq(1), any(), any());
        }

        @Test
        void req18_nameOf101CharactersIsRejected() {
            assertEquals("Tên gói tối đa 100 ký tự.", assertThrows(BadRequestException.class,
                    () -> service.createPlan(create("G".repeat(101), 100_000L, List.of()))).getMessage());
            verify(planRepository, never()).insertPlan(any(), any(), anyInt(), any(), any());
        }

        @org.junit.jupiter.params.ParameterizedTest
        @org.junit.jupiter.params.provider.NullAndEmptySource
        @org.junit.jupiter.params.provider.ValueSource(strings = {"   "})
        void req18_nameIsRequired(String name) {
            assertEquals("Vui lòng nhập tên gói.", assertThrows(BadRequestException.class,
                    () -> service.createPlan(create(name, 100_000L, List.of()))).getMessage());
        }

        @org.junit.jupiter.params.ParameterizedTest
        @org.junit.jupiter.params.provider.ValueSource(longs = {10_000L, 10_001L, 99_999_999L, 100_000_000L})
        void req18_priceWithinRangeIsAccepted(long price) {
            insertSucceeds();

            service.createPlan(create("Gói mới", price, List.of()));

            verify(planRepository).insertPlan(any(), eq("Gói mới"), eq(1), eq(BigDecimal.valueOf(price)), any());
        }

        @org.junit.jupiter.params.ParameterizedTest
        @org.junit.jupiter.params.provider.ValueSource(longs = {9_999L, 100_000_001L})
        void req18_priceOutsideRangeIsRejected(long price) {
            assertEquals(PaymentMessages.MSG36_PRICE_RANGE, assertThrows(BadRequestException.class,
                    () -> service.createPlan(create("Gói mới", price, List.of()))).getMessage());
            verify(planRepository, never()).insertPlan(any(), any(), anyInt(), any(), any());
        }

        /**
         * So sánh không phân biệt hoa thường do câu truy vấn existsByPlanNameIgnoreCase của Spring Data thực hiện ở
         * cơ sở dữ liệu. Test đơn vị chỉ xác nhận service dùng đúng truy vấn đó và chặn khi tên đã tồn tại.
         */
        @Test
        void req18_duplicateNameInDifferentCaseIsRejectedOnCreate() {
            when(planRepository.existsByPlanNameIgnoreCase("GÓI 6 THÁNG")).thenReturn(true);

            assertEquals(PaymentMessages.PLAN_NAME_DUPLICATE, assertThrows(ConflictException.class,
                    () -> service.createPlan(create("GÓI 6 THÁNG", 100_000L, List.of()))).getMessage());
            verify(planRepository).existsByPlanNameIgnoreCase("GÓI 6 THÁNG");
            verify(planRepository, never()).insertPlan(any(), any(), anyInt(), any(), any());
        }

        // ----- REQ-19: mở bán / ngừng bán -----

        @Test
        void req19_disablingAnActivePlanWritesInactiveState() {
            MembershipPlan existing = plan(true);
            when(planRepository.findById(existing.getPlanId())).thenReturn(Optional.of(existing));
            doAnswer(inv -> {
                existing.setIsActive(inv.getArgument(1));
                return 1;
            }).when(planRepository).updateActive(any(), anyBoolean());

            var view = service.setActive(existing.getPlanId().toString(), false);

            verify(planRepository).updateActive(existing.getPlanId(), false);
            assertFalse(view.active());
        }

        @Test
        void req19_enablingAnInactivePlanWritesActiveState() {
            MembershipPlan existing = plan(false);
            when(planRepository.findById(existing.getPlanId())).thenReturn(Optional.of(existing));
            doAnswer(inv -> {
                existing.setIsActive(inv.getArgument(1));
                return 1;
            }).when(planRepository).updateActive(any(), anyBoolean());

            var view = service.setActive(existing.getPlanId().toString(), true);

            verify(planRepository).updateActive(existing.getPlanId(), true);
            assertTrue(view.active());
        }

        @Test
        void req19_unknownPlanIsNotFound() {
            when(planRepository.findById(any())).thenReturn(Optional.empty());

            assertEquals(PaymentMessages.PLAN_NOT_FOUND, assertThrows(ResourceNotFoundException.class,
                    () -> service.setActive(UUID.randomUUID().toString(), true)).getMessage());
            verify(planRepository, never()).updateActive(any(), anyBoolean());
        }
    }

}
