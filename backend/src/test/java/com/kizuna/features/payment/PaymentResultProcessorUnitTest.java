package com.kizuna.features.payment;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.TutorState;
import com.kizuna.core.entity.User;
import com.kizuna.features.payment.entity.*;
import com.kizuna.features.payment.repository.MembershipTutorRepository;
import com.kizuna.features.payment.repository.PaymentTransactionRepository;
import com.kizuna.features.payment.repository.TutorMembershipRepository;
import com.kizuna.features.payment.service.*;
import com.kizuna.features.payment.service.PaymentResultProcessor.Outcome;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của PaymentResultProcessor (xử lý kết quả thanh toán một lần duy nhất). */
class PaymentResultProcessorUnitTest {

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));

    PaymentTransactionRepository transactionRepository;
    TutorMembershipRepository membershipRepository;
    MembershipTutorRepository tutorRepository;
    PaymentNotificationService mail;
    PaymentResultProcessor processor;
    PaymentTransaction tx;
    Tutor tutor;

    @BeforeEach
    void setUp() {
        transactionRepository = mock(PaymentTransactionRepository.class);
        membershipRepository = mock(TutorMembershipRepository.class);
        tutorRepository = mock(MembershipTutorRepository.class);
        mail = mock(PaymentNotificationService.class);
        processor = new PaymentResultProcessor(transactionRepository, membershipRepository, tutorRepository, new MembershipPeriodCalculator(), mail);
        User user = User.builder().userId(UUID.randomUUID()).email("gs@kizuna.test").fullName("Gia sư A").build();
        MembershipPlan plan = MembershipPlan.builder().planId(UUID.randomUUID()).planName("Gói 1 tháng")
                .durationMonths(1).price(new BigDecimal("199000.00")).isActive(true).build();
        tx = PaymentTransaction.builder().transactionId(UUID.randomUUID()).user(user).plan(plan)
                .amount(new BigDecimal("199000.00")).status(PaymentTransactionStatus.PENDING).transactionTime(OffsetDateTime.now()).build();
        tutor = Tutor.builder().tutorId(UUID.randomUUID()).user(user).verificationStatus(TutorVerificationStatus.APPROVED)
                .tutorState(TutorState.APPROVED_UNPAID).membershipStatus(TutorMembershipStatus.FREE).build();
        when(transactionRepository.findLockedById(tx.getTransactionId())).thenReturn(Optional.of(tx));
        when(tutorRepository.findLockedByUserId(user.getUserId())).thenReturn(Optional.of(tutor));
        when(membershipRepository.findFirstByTransactionRef(anyString())).thenReturn(Optional.empty());
        when(membershipRepository.findMaxEndDate(any(), any())).thenReturn(Optional.empty());
    }

    GatewayResult result(String code, String status, Long amount) {
        return new GatewayResult(tx.getTxnRef(), code, status, "14123456", amount, "NCB");
    }

    TutorMembership savedMembership() {
        ArgumentCaptor<TutorMembership> c = ArgumentCaptor.forClass(TutorMembership.class);
        verify(membershipRepository).save(c.capture());
        return c.getValue();
    }

    @Nested
    class Process {

        @Test
        void activates() {
            assertEquals(Outcome.ACTIVATED, processor.process(result("00", "00", 19_900_000L)));
            TutorMembership m = savedMembership();
            assertEquals(TODAY, m.getStartDate());
            assertEquals(TODAY.plusMonths(1).minusDays(1), m.getEndDate());
            assertEquals(PaymentTransactionStatus.SUCCESS, tx.getStatus());
            assertEquals("14123456", tx.getGatewayTransactionId());
            assertEquals(TutorState.ACTIVE_PAID, tutor.getTutorState());
            verify(mail).membershipActivatedAfterCommit(eq("gs@kizuna.test"), eq("Gia sư A"), eq("Gói 1 tháng"), any(), any(), eq(199_000L));
        }

        @Test
        void stacks() {
            when(membershipRepository.findMaxEndDate(tutor.getTutorId(), TutorMembershipState.ACTIVE)).thenReturn(Optional.of(TODAY.plusDays(10)));
            processor.process(result("00", "00", 19_900_000L));
            assertEquals(TODAY.plusDays(11), savedMembership().getStartDate());
        }

        @Test
        void failed() {
            assertEquals(Outcome.FAILED, processor.process(result("24", "02", 19_900_000L)));
            assertEquals(PaymentTransactionStatus.FAILED, tx.getStatus());
            verify(membershipRepository, never()).save(any());
        }

        @Test
        void stillPending() {
            assertEquals(Outcome.STILL_PENDING, processor.process(result("00", "01", 19_900_000L)));
            assertEquals(PaymentTransactionStatus.PENDING, tx.getStatus());
        }

        @Test
        void idempotent() {
            tx.setStatus(PaymentTransactionStatus.SUCCESS);
            assertEquals(Outcome.ALREADY_PROCESSED, processor.process(result("00", "00", 19_900_000L)));
            verify(membershipRepository, never()).save(any());
        }

        @Test
        void amountMismatch() {
            assertEquals(Outcome.AMOUNT_MISMATCH, processor.process(result("00", "00", 19_900_001L)));
            assertEquals(PaymentTransactionStatus.PENDING, tx.getStatus());
        }

        @Test
        void notFound() {
            assertEquals(Outcome.NOT_FOUND, processor.process(new GatewayResult("abc", "00", "00", "1", 19_900_000L, "NCB")));
            assertEquals(Outcome.NOT_FOUND, processor.process(new GatewayResult(
                    UUID.randomUUID().toString().replace("-", ""), "00", "00", "1", 19_900_000L, "NCB")));
        }
    }
}
