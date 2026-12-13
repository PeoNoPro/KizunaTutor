package com.kizuna.features.payment;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.TutorState;
import com.kizuna.core.entity.User;
import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.payment.entity.TutorMembership;
import com.kizuna.features.payment.entity.TutorMembershipState;
import com.kizuna.features.payment.entity.TutorMembershipStatus;
import com.kizuna.features.payment.repository.MembershipTutorRepository;
import com.kizuna.features.payment.repository.TutorMembershipRepository;
import com.kizuna.features.payment.service.MembershipExpiryService;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của MembershipExpiryService (gói hội viên hết hạn). */
class MembershipExpiryServiceUnitTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 4);

    TutorMembershipRepository membershipRepository;
    MembershipTutorRepository tutorRepository;
    NotificationEvents events;
    MembershipExpiryService service;
    Tutor tutor;

    @BeforeEach
    void setUp() {
        membershipRepository = mock(TutorMembershipRepository.class);
        tutorRepository = mock(MembershipTutorRepository.class);
        events = mock(NotificationEvents.class);
        service = new MembershipExpiryService(membershipRepository, tutorRepository);
        ReflectionTestUtils.setField(service, "notificationEvents", events);
        tutor = Tutor.builder().tutorId(UUID.randomUUID()).user(User.builder().userId(UUID.randomUUID()).build())
                .verificationStatus(TutorVerificationStatus.APPROVED).tutorState(TutorState.ACTIVE_PAID)
                .membershipStatus(TutorMembershipStatus.PREMIUM).build();
        when(membershipRepository.existsByTutorTutorId(tutor.getTutorId())).thenReturn(true);
        when(tutorRepository.findWithUserByTutorId(tutor.getTutorId())).thenReturn(Optional.of(tutor));
        when(tutorRepository.findLockedByTutorId(tutor.getTutorId())).thenReturn(Optional.of(tutor));
    }

    static TutorMembership membership(TutorMembershipState status, LocalDate end) {
        return TutorMembership.builder().status(status).startDate(end.minusMonths(1)).endDate(end).build();
    }

    TutorMembership endedYesterday(long validLeft) {
        TutorMembership ended = membership(TutorMembershipState.ACTIVE, TODAY.minusDays(1));
        when(membershipRepository.countEndedBefore(any(), any(), any())).thenReturn(1L);
        when(membershipRepository.countValidOn(any(), any(), any())).thenReturn(validLeft);
        when(membershipRepository.findEndedBefore(any(), any(), any())).thenReturn(List.of(ended));
        return ended;
    }

    @Nested
    class Refresh {

        @Test
        void expires() {
            TutorMembership ended = endedYesterday(0);
            service.refresh(tutor.getTutorId(), TODAY);
            assertEquals(TutorMembershipState.EXPIRED, ended.getStatus());
            assertEquals(TutorState.APPROVED_UNPAID, tutor.getTutorState());
            assertEquals(TutorMembershipStatus.EXPIRED, tutor.getMembershipStatus());
            verify(events).publish(eq("membership:" + tutor.getTutorId() + ":expired:" + TODAY.minusDays(1)), eq("PAYMENT"),
                    eq("Gói hội viên đã hết hạn"), anyString(), eq("/tutor/membership"), any());
        }

        @Test
        void stackedStillValid() {
            TutorMembership ended = endedYesterday(1);
            service.refresh(tutor.getTutorId(), TODAY);
            assertEquals(TutorMembershipState.EXPIRED, ended.getStatus());
            assertEquals(TutorState.ACTIVE_PAID, tutor.getTutorState());
            verifyNoInteractions(events);
        }

        @Test
        void endsToday() {
            when(membershipRepository.countValidOn(any(), any(), any())).thenReturn(1L);
            service.refresh(tutor.getTutorId(), TODAY);
            verify(tutorRepository, never()).findLockedByTutorId(any());
        }

        @Test
        void staleState() {
            service.refresh(tutor.getTutorId(), TODAY);
            assertEquals(TutorState.APPROVED_UNPAID, tutor.getTutorState());
            verifyNoInteractions(events);
        }

        @Test
        void neverHad() {
            when(membershipRepository.existsByTutorTutorId(tutor.getTutorId())).thenReturn(false);
            service.refresh(tutor.getTutorId(), TODAY);
            assertEquals(TutorState.ACTIVE_PAID, tutor.getTutorState());
            verify(tutorRepository, never()).findWithUserByTutorId(any());
        }

        @Test
        void tutorMissing() {
            when(tutorRepository.findWithUserByTutorId(tutor.getTutorId())).thenReturn(Optional.empty());
            endedYesterday(0);
            service.refresh(tutor.getTutorId(), TODAY);
            verify(membershipRepository, never()).findEndedBefore(any(), any(), any());
        }
    }

    @Nested
    class NeedsRefresh {

        @Test
        void valid() {
            assertFalse(MembershipExpiryService.needsRefresh(tutor, List.of(membership(TutorMembershipState.ACTIVE, TODAY.plusDays(5))), TODAY));
        }

        @Test
        void ended() {
            assertTrue(MembershipExpiryService.needsRefresh(tutor, List.of(membership(TutorMembershipState.ACTIVE, TODAY.minusDays(1))), TODAY));
        }

        @Test
        void endsToday() {
            assertFalse(MembershipExpiryService.needsRefresh(tutor, List.of(membership(TutorMembershipState.ACTIVE, TODAY)), TODAY));
        }

        @Test
        void staleState() {
            List<TutorMembership> onlyExpired = List.of(membership(TutorMembershipState.EXPIRED, TODAY.minusDays(10)));
            assertTrue(MembershipExpiryService.needsRefresh(tutor, onlyExpired, TODAY));
            tutor.setTutorState(TutorState.APPROVED_UNPAID);
            tutor.setMembershipStatus(TutorMembershipStatus.EXPIRED);
            assertFalse(MembershipExpiryService.needsRefresh(tutor, onlyExpired, TODAY));
        }

        @Test
        void noData() {
            assertFalse(MembershipExpiryService.needsRefresh(tutor, List.of(), TODAY));
            assertFalse(MembershipExpiryService.needsRefresh(tutor, null, TODAY));
            assertFalse(MembershipExpiryService.needsRefresh(null, List.of(membership(TutorMembershipState.ACTIVE, TODAY)), TODAY));
        }
    }
}
