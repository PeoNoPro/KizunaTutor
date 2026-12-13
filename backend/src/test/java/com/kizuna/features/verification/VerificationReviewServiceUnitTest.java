package com.kizuna.features.verification;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.TutorState;
import com.kizuna.core.entity.User;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.features.verification.dto.request.*;
import com.kizuna.features.verification.dto.response.*;
import com.kizuna.features.verification.entity.*;
import com.kizuna.features.verification.repository.TutorCredentialRepository;
import com.kizuna.features.verification.repository.TutorVerificationHistoryRepository;
import com.kizuna.features.verification.repository.VerificationTutorRepository;
import com.kizuna.features.verification.service.*;
import com.kizuna.features.verification.service.impl.VerificationReviewServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của VerificationReviewService (FE-03, FE-16, FE-17). */
@SuppressWarnings("unchecked")
class VerificationReviewServiceUnitTest {


    VerificationTutorRepository tutorRepository;
    TutorVerificationHistoryRepository historyRepository;
    TutorCredentialRepository credentialRepository;
    VerificationNotificationService mail;
    VerificationDocumentStorage storage;
    VerificationReviewServiceImpl service;
    final UUID officerId = UUID.randomUUID();
    final User officer = User.builder().userId(officerId).fullName("Cán bộ A").build();
    Tutor tutor;

    @BeforeEach
    void setUp() {
        tutorRepository = mock(VerificationTutorRepository.class);
        historyRepository = mock(TutorVerificationHistoryRepository.class);
        credentialRepository = mock(TutorCredentialRepository.class);
        mail = mock(VerificationNotificationService.class);
        storage = mock(VerificationDocumentStorage.class);
        UserRepository userRepository = mock(UserRepository.class);
        CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
        tutor = Tutor.builder().tutorId(UUID.randomUUID())
                .user(User.builder().userId(UUID.randomUUID()).email("gs@kizuna.test").fullName("Gia sư B").build())
                .verificationStatus(TutorVerificationStatus.PENDING).tutorState(TutorState.PENDING_VERIFICATION).build();
        when(currentUser.requireCurrentUser()).thenReturn(officer);
        when(userRepository.getReferenceById(officerId)).thenReturn(officer);
        when(tutorRepository.findLockedByTutorId(tutor.getTutorId())).thenReturn(Optional.of(tutor));
        when(tutorRepository.findWithUserByTutorId(tutor.getTutorId())).thenReturn(Optional.of(tutor));
        when(tutorRepository.findById(tutor.getTutorId())).thenReturn(Optional.of(tutor));
        when(historyRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(storage.contentType(any())).thenReturn("application/pdf");
        VerificationStateMachine stateMachine = new VerificationStateMachine(historyRepository, credentialRepository);
        VerificationViewAssembler assembler = new VerificationViewAssembler(credentialRepository, historyRepository, storage);
        service = new VerificationReviewServiceImpl(tutorRepository, credentialRepository, historyRepository, userRepository,
                storage, stateMachine, assembler, mail, currentUser);
    }

    TutorVerificationHistory savedHistory() {
        ArgumentCaptor<TutorVerificationHistory> c = ArgumentCaptor.forClass(TutorVerificationHistory.class);
        verify(historyRepository).save(c.capture());
        return c.getValue();
    }

    RejectVerificationRequest.RejectVerificationRequestBuilder reject() {
        return RejectVerificationRequest.builder().reasonCode("OTHER").internalNote("Ghi chú");
    }

    void pendingUpdate(String jlpt) {
        tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
        tutor.setHighestJlptLevel("N2");
        when(historyRepository.findTimeline(tutor.getTutorId())).thenReturn(List.of(
                TutorVerificationHistory.builder().action(TutorVerifAction.SUBMIT).build(),
                TutorVerificationHistory.builder().action(TutorVerifAction.APPROVE).build(),
                TutorVerificationHistory.builder().action(TutorVerifAction.SUBMIT)
                        .internalNote(ProfileUpdateTimeline.submitNotes("N2", jlpt)).build()));
    }

    Pageable queuePage(VerificationQueueQuery q) {
        when(tutorRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());
        service.getQueue(q);
        ArgumentCaptor<Pageable> p = ArgumentCaptor.forClass(Pageable.class);
        verify(tutorRepository).findAll(any(Specification.class), p.capture());
        return p.getValue();
    }

    VerificationTutorRepository.StatusCounts counts(long total, long unverified, long pending, long over24h) {
        VerificationTutorRepository.StatusCounts c = mock(VerificationTutorRepository.StatusCounts.class);
        when(c.getTotal()).thenReturn(total);
        when(c.getUnverified()).thenReturn(unverified);
        when(c.getPending()).thenReturn(pending);
        when(c.getPendingOver24h()).thenReturn(over24h);
        return c;
    }

    // =====================================================================================

    @Nested
    class GetSummary {

        @Test
        void countsAreMapped() {
            var c = counts(10, 2, 3, 1);
            when(tutorRepository.countSummary(any(), any(), any(), any(), any(), any(), any())).thenReturn(c);
            VerificationSummaryResponse r = service.getSummary();
            assertEquals(10, r.getTotalTutors());
            assertEquals(2, r.getNotSubmittedCount());
            assertEquals(3, r.getPendingCount());
            assertEquals(1, r.getPendingOver24h());
        }

        @Test
        void decisionsThisMonth() {
            TutorVerificationHistoryRepository.DecisionCounts d = mock(TutorVerificationHistoryRepository.DecisionCounts.class);
            when(d.getApproved()).thenReturn(4L);
            when(d.getRejected()).thenReturn(1L);
            when(historyRepository.countDecisions(any(), any(), any(), any())).thenReturn(d);
            VerificationSummaryResponse r = service.getSummary();
            assertEquals(4, r.getApprovedThisMonth());
            assertEquals(1, r.getRejectedThisMonth());
        }

        @Test
        void profileUpdatesWaiting() {
            when(historyRepository.countPendingProfileUpdates(any(), any(), any())).thenReturn(2L);
            assertEquals(2, service.getSummary().getProfileUpdatePendingCount());
        }

        @Test
        void emptySystemGivesZero() {
            VerificationSummaryResponse r = service.getSummary();
            assertEquals(0, r.getTotalTutors());
            assertEquals(0, r.getPendingCount());
            assertEquals(0, r.getApprovedThisMonth());
        }

        @Test
        void nullCountsAreZero() {
            var c = mock(VerificationTutorRepository.StatusCounts.class);
            when(tutorRepository.countSummary(any(), any(), any(), any(), any(), any(), any())).thenReturn(c);
            VerificationSummaryResponse r = service.getSummary();
            assertEquals(0, r.getTotalTutors());
            assertEquals(0, r.getNeedsInfoCount());
        }
    }

    @Nested
    class GetQueue {

        @Test
        void pendingQueue() {
            when(tutorRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(tutor)));
            VerificationQueueItemResponse item = service.getQueue(VerificationQueueQuery.builder().status("PENDING").build()).getContent().get(0);
            assertEquals("PENDING", item.getStatus());
            assertEquals("Gia sư B", item.getFullName());
        }

        @Test
        void defaultPageSize() {
            assertEquals(10, queuePage(VerificationQueueQuery.builder().size(0).build()).getPageSize());
        }

        @Test
        void maxPageSize() {
            assertEquals(50, queuePage(VerificationQueueQuery.builder().size(51).build()).getPageSize());
        }

        @Test
        void keywordTooLong() {
            assertThrows(VerificationException.class,
                    () -> service.getQueue(VerificationQueueQuery.builder().keyword("a".repeat(101)).build()));
        }

        @Test
        void invalidJlpt() {
            assertTrue(assertThrows(VerificationException.class,
                    () -> service.getQueue(VerificationQueueQuery.builder().jlptLevel("N6").build())).getFields().containsKey("jlptLevel"));
        }

        @Test
        void reversedDateRange() {
            assertThrows(VerificationException.class, () -> service.getQueue(VerificationQueueQuery.builder()
                    .submittedFrom(LocalDate.of(2026, 11, 3)).submittedTo(LocalDate.of(2026, 11, 1)).build()));
        }

        @Test
        void profileUpdateShownAsWaiting() {
            tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
            when(historyRepository.findTimeline(tutor.getTutorId())).thenReturn(List.of(
                    TutorVerificationHistory.builder().action(TutorVerifAction.APPROVE).build(),
                    TutorVerificationHistory.builder().action(TutorVerifAction.SUBMIT).internalNote(ProfileUpdateTimeline.MARKER)
                            .createdAt(OffsetDateTime.now()).build()));
            when(tutorRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(tutor)));
            VerificationQueueItemResponse item = service.getQueue(VerificationQueueQuery.builder().build()).getContent().get(0);
            assertEquals("Chờ xét duyệt (cập nhật hồ sơ)", item.getStatusLabel());
        }
    }

    @Nested
    class GetDetail {

        @Test
        void pendingDetail() {
            assertEquals("PENDING", service.getDetail(tutor.getTutorId()).getStatus());
        }

        @Test
        void approvedDetail() {
            tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
            assertEquals("APPROVED", service.getDetail(tutor.getTutorId()).getStatus());
        }

        @Test
        void documentsListed() {
            TutorCredential a = TutorCredential.builder().credentialId(UUID.randomUUID()).tutor(tutor)
                    .credentialType(CredentialType.IDENTITY_DOCUMENT).title("CCCD").storageKey("a.pdf").build();
            TutorCredential b = TutorCredential.builder().credentialId(UUID.randomUUID()).tutor(tutor)
                    .credentialType(CredentialType.JLPT_CERTIFICATE).title("JLPT").storageKey("b.pdf").build();
            when(credentialRepository.findByTutor_TutorIdOrderByUploadedAtAsc(tutor.getTutorId())).thenReturn(List.of(a, b));
            assertEquals(2, service.getDetail(tutor.getTutorId()).getDocuments().size());
        }

        @Test
        void unsubmittedIsHidden() {
            tutor.setVerificationStatus(TutorVerificationStatus.UNVERIFIED);
            assertEquals("NOT_FOUND", assertThrows(VerificationException.class, () -> service.getDetail(tutor.getTutorId())).getCode());
        }

        @Test
        void unknownTutor() {
            withCode("NOT_FOUND", assertThrows(VerificationException.class, () -> service.getDetail(UUID.randomUUID())));
        }
    }

    @Nested
    class LoadDocumentFile {

        TutorCredential doc() {
            TutorCredential c = TutorCredential.builder().credentialId(UUID.randomUUID()).tutor(tutor)
                    .credentialType(CredentialType.JLPT_CERTIFICATE).title("JLPT N2").storageKey(UUID.randomUUID() + ".pdf").build();
            when(credentialRepository.findByCredentialIdAndTutor_TutorId(c.getCredentialId(), tutor.getTutorId())).thenReturn(Optional.of(c));
            return c;
        }

        @Test
        void fileReturned() {
            TutorCredential c = doc();
            when(storage.load(c)).thenReturn(Optional.of("%PDF".getBytes(StandardCharsets.US_ASCII)));
            DocumentFile f = service.loadDocumentFile(tutor.getTutorId(), c.getCredentialId());
            assertEquals("application/pdf", f.contentType());
            assertEquals(4, f.content().length);
        }

        @Test
        void fileNameFromTitle() {
            TutorCredential c = doc();
            when(storage.load(c)).thenReturn(Optional.of(new byte[]{1}));
            assertTrue(service.loadDocumentFile(tutor.getTutorId(), c.getCredentialId()).fileName().startsWith("JLPT N2"));
        }

        @Test
        void missingFile() {
            TutorCredential c = doc();
            when(storage.load(c)).thenReturn(Optional.empty());
            withCode("NOT_FOUND", assertThrows(VerificationException.class, () -> service.loadDocumentFile(tutor.getTutorId(), c.getCredentialId())));
        }

        @Test
        void otherTutorsDocument() {
            withCode("NOT_FOUND", assertThrows(VerificationException.class, () -> service.loadDocumentFile(tutor.getTutorId(), UUID.randomUUID())));
        }

        @Test
        void unknownTutor() {
            withCode("NOT_FOUND", assertThrows(VerificationException.class, () -> service.loadDocumentFile(UUID.randomUUID(), UUID.randomUUID())));
        }
    }

    @Nested
    class Approve {

        @Test
        void approves() {
            DecisionResultResponse r = service.approve(tutor.getTutorId());
            assertEquals(TutorVerificationStatus.APPROVED, tutor.getVerificationStatus());
            assertEquals(TutorState.APPROVED_UNPAID, tutor.getTutorState());
            verify(credentialRepository).updateStatusForTutor(tutor.getTutorId(), TutorCredentialStatus.PENDING, TutorCredentialStatus.VERIFIED);
            assertSame(officer, savedHistory().getOfficer());
            assertEquals(VerificationReviewServiceImpl.MSG_APPROVED, r.getMessage());
        }

        @Test
        void emailSent() {
            service.approve(tutor.getTutorId());
            verify(mail).approvedAfterCommit("gs@kizuna.test", "Gia sư B");
        }

        @Test
        void paidTutorKeepsState() {
            tutor.setTutorState(TutorState.ACTIVE_PAID);
            service.approve(tutor.getTutorId());
            assertEquals(TutorState.ACTIVE_PAID, tutor.getTutorState());
        }

        @Test
        void alreadyProcessed() {
            tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
            assertEquals("ALREADY_PROCESSED", assertThrows(VerificationException.class, () -> service.approve(tutor.getTutorId())).getCode());
            verify(historyRepository, never()).save(any());
            verifyNoInteractions(mail);
        }

        @Test
        void rejectedProfile() {
            tutor.setVerificationStatus(TutorVerificationStatus.REJECTED);
            withCode("ALREADY_PROCESSED", assertThrows(VerificationException.class, () -> service.approve(tutor.getTutorId())));
        }

        @Test
        void unknownTutor() {
            withCode("NOT_FOUND", assertThrows(VerificationException.class, () -> service.approve(UUID.randomUUID())));
        }
    }

    @Nested
    class Reject {

        @Test
        void rejects() {
            service.reject(tutor.getTutorId(), RejectVerificationRequest.builder().reasonCode("INFORMATION_MISMATCH")
                    .feedback("Họ tên không khớp").internalNote("Đã đối chiếu CCCD").build());
            assertEquals(TutorVerificationStatus.REJECTED, tutor.getVerificationStatus());
            assertEquals(RejectionReason.INFORMATION_MISMATCH, savedHistory().getReasonCode());
            verify(mail).rejectedAfterCommit(eq("gs@kizuna.test"), eq("Gia sư B"), anyString(), eq("Họ tên không khớp"), any());
        }

        @Test
        void reasonAndNoteRequired() {
            VerificationException ex = assertThrows(VerificationException.class,
                    () -> service.reject(tutor.getTutorId(), RejectVerificationRequest.builder().feedback("x").build()));
            assertEquals(VerificationReviewServiceImpl.MSG_REJECT_REQUIRED, ex.getMessage());
            assertTrue(ex.getFields().containsKey("reasonCode"));
            assertTrue(ex.getFields().containsKey("internalNote"));
        }

        @Test
        void note2000Accepted() {
            service.reject(tutor.getTutorId(), reject().internalNote("n".repeat(2000)).build());
            assertEquals(2000, savedHistory().getInternalNote().length());
        }

        @Test
        void note2001Rejected() {
            assertEquals("Ghi chú nội bộ tối đa 2.000 ký tự.", assertThrows(VerificationException.class,
                    () -> service.reject(tutor.getTutorId(), reject().internalNote("n".repeat(2001)).build())).getFields().get("internalNote"));
            assertEquals(TutorVerificationStatus.PENDING, tutor.getVerificationStatus());
        }

        @Test
        void feedback2001Rejected() {
            assertEquals("Phản hồi gửi gia sư tối đa 2.000 ký tự.", assertThrows(VerificationException.class,
                    () -> service.reject(tutor.getTutorId(), reject().feedback("f".repeat(2001)).build())).getFields().get("feedback"));
        }

        @Test
        void alreadyProcessed() {
            tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
            assertEquals("ALREADY_PROCESSED", assertThrows(VerificationException.class,
                    () -> service.reject(tutor.getTutorId(), reject().build())).getCode());
        }
    }

    @Nested
    class RequestInfo {

        @Test
        void requests() {
            DecisionResultResponse r = service.requestInfo(tutor.getTutorId(), new RequestInfoRequest("Ảnh CCCD bị mờ"));
            assertEquals(TutorVerificationStatus.ADDITIONAL_INFO_REQUIRED, tutor.getVerificationStatus());
            assertEquals(VerificationReviewServiceImpl.MSG_INFO_REQUESTED, r.getMessage());
            verify(mail).infoRequestedAfterCommit("gs@kizuna.test", "Gia sư B", "Ảnh CCCD bị mờ");
        }

        @Test
        void messageRequired() {
            assertEquals(VerificationReviewServiceImpl.MSG_INFO_REQUIRED, assertThrows(VerificationException.class,
                    () -> service.requestInfo(tutor.getTutorId(), new RequestInfoRequest("   "))).getMessage());
            verifyNoInteractions(mail);
        }

        @Test
        void message2000Accepted() {
            service.requestInfo(tutor.getTutorId(), new RequestInfoRequest("m".repeat(2000)));
            assertEquals(TutorVerifAction.REQUEST_INFO, savedHistory().getAction());
        }

        @Test
        void message2001Rejected() {
            assertEquals("Nội dung yêu cầu tối đa 2.000 ký tự.", assertThrows(VerificationException.class,
                    () -> service.requestInfo(tutor.getTutorId(), new RequestInfoRequest("m".repeat(2001)))).getFields().get("message"));
        }

        @Test
        void alreadyProcessed() {
            tutor.setVerificationStatus(TutorVerificationStatus.ADDITIONAL_INFO_REQUIRED);
            assertEquals("ALREADY_PROCESSED", assertThrows(VerificationException.class,
                    () -> service.requestInfo(tutor.getTutorId(), new RequestInfoRequest("x"))).getCode());
        }
    }

    @Nested
    class GetHistory {

        @Test
        void timeline() {
            when(historyRepository.findTimeline(tutor.getTutorId())).thenReturn(List.of(
                    TutorVerificationHistory.builder().action(TutorVerifAction.SUBMIT).build(),
                    TutorVerificationHistory.builder().action(TutorVerifAction.APPROVE).officer(officer).build()));
            List<VerificationHistoryItemResponse> items = service.getHistory(tutor.getTutorId());
            assertEquals(List.of("SUBMIT", "APPROVE"), items.stream().map(VerificationHistoryItemResponse::getAction).toList());
        }

        @Test
        void officerName() {
            when(historyRepository.findTimeline(tutor.getTutorId())).thenReturn(List.of(
                    TutorVerificationHistory.builder().action(TutorVerifAction.APPROVE).officer(officer).build()));
            assertEquals("Cán bộ A", service.getHistory(tutor.getTutorId()).get(0).getOfficerName());
        }

        @Test
        void rejectReason() {
            when(historyRepository.findTimeline(tutor.getTutorId())).thenReturn(List.of(
                    TutorVerificationHistory.builder().action(TutorVerifAction.REJECT).reasonCode(RejectionReason.INFORMATION_MISMATCH)
                            .feedback("Sai tên").build()));
            VerificationHistoryItemResponse item = service.getHistory(tutor.getTutorId()).get(0);
            assertEquals("Thông tin không trùng khớp với giấy tờ", item.getReasonLabel());
            assertEquals("Sai tên", item.getFeedback());
        }

        @Test
        void emptyHistory() {
            assertTrue(service.getHistory(tutor.getTutorId()).isEmpty());
        }

        @Test
        void unknownTutor() {
            withCode("NOT_FOUND", assertThrows(VerificationException.class, () -> service.getHistory(UUID.randomUUID())));
        }
    }

    @Nested
    class ApproveProfileUpdate {

        @Test
        void appliesJlpt() {
            pendingUpdate("N1");
            DecisionResultResponse r = service.approveProfileUpdate(tutor.getTutorId());
            assertEquals("N1", tutor.getHighestJlptLevel());
            verify(credentialRepository).updateStatusForTutor(tutor.getTutorId(), TutorCredentialStatus.PENDING, TutorCredentialStatus.VERIFIED);
            assertTrue(ProfileUpdateTimeline.isUpdateRow(savedHistory()));
            assertEquals(VerificationReviewServiceImpl.MSG_UPDATE_APPROVED, r.getMessage());
        }

        @Test
        void removesRequestedDocument() {
            TutorCredential doc = TutorCredential.builder().credentialId(UUID.randomUUID()).title("JLPT N3 cũ")
                    .storageKey("old.pdf").verifiedStatus(TutorCredentialStatus.VERIFIED).build();
            tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
            when(historyRepository.findTimeline(tutor.getTutorId())).thenReturn(List.of(
                    TutorVerificationHistory.builder().action(TutorVerifAction.APPROVE).build(),
                    TutorVerificationHistory.builder().action(TutorVerifAction.SUBMIT).internalNote(ProfileUpdateTimeline.submitNotes("N2", null,
                            List.of(new ProfileUpdateTimeline.RemovedDocument(doc.getCredentialId(), doc.getTitle())))).build()));
            when(credentialRepository.findByCredentialIdAndTutor_TutorId(doc.getCredentialId(), tutor.getTutorId())).thenReturn(Optional.of(doc));
            service.approveProfileUpdate(tutor.getTutorId());
            verify(credentialRepository).delete(doc);
            verify(storage).deleteLegacyAfterCommit("old.pdf");
        }

        @Test
        void alreadyHandled() {
            tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
            when(historyRepository.findTimeline(tutor.getTutorId())).thenReturn(List.of(
                    TutorVerificationHistory.builder().action(TutorVerifAction.SUBMIT).internalNote(ProfileUpdateTimeline.MARKER).build(),
                    TutorVerificationHistory.builder().action(TutorVerifAction.APPROVE).internalNote(ProfileUpdateTimeline.MARKER).build()));
            assertEquals("ALREADY_PROCESSED", assertThrows(VerificationException.class,
                    () -> service.approveProfileUpdate(tutor.getTutorId())).getCode());
        }

        @Test
        void noRequest() {
            tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
            assertThrows(VerificationException.class, () -> service.approveProfileUpdate(tutor.getTutorId()));
            verify(historyRepository, never()).save(any());
        }

        @Test
        void unknownTutor() {
            withCode("NOT_FOUND", assertThrows(VerificationException.class, () -> service.approveProfileUpdate(UUID.randomUUID())));
        }
    }

    @Nested
    class RejectProfileUpdate {

        @Test
        void rejects() {
            pendingUpdate("N1");
            DecisionResultResponse r = service.rejectProfileUpdate(tutor.getTutorId(), new RejectProfileUpdateRequest("Chứng chỉ bị mờ"));
            assertEquals("N2", tutor.getHighestJlptLevel());
            verify(credentialRepository).updateStatusForTutor(tutor.getTutorId(), TutorCredentialStatus.PENDING, TutorCredentialStatus.REJECTED);
            assertEquals("Chứng chỉ bị mờ", savedHistory().getFeedback());
            assertEquals(VerificationReviewServiceImpl.MSG_UPDATE_REJECTED, r.getMessage());
        }

        @Test
        void reasonRequired() {
            pendingUpdate("N1");
            assertEquals("VALIDATION_FAILED", assertThrows(VerificationException.class,
                    () -> service.rejectProfileUpdate(tutor.getTutorId(), new RejectProfileUpdateRequest(" "))).getCode());
        }

        @Test
        void reason2000Accepted() {
            pendingUpdate("N1");
            service.rejectProfileUpdate(tutor.getTutorId(), new RejectProfileUpdateRequest("r".repeat(2000)));
            assertEquals(2000, savedHistory().getFeedback().length());
        }

        @Test
        void reason2001Rejected() {
            pendingUpdate("N1");
            assertEquals("Lý do tối đa 2.000 ký tự.", assertThrows(VerificationException.class,
                    () -> service.rejectProfileUpdate(tutor.getTutorId(), new RejectProfileUpdateRequest("r".repeat(2001)))).getFields().get("feedback"));
            verify(credentialRepository, never()).updateStatusForTutor(any(), any(), any());
        }

        @Test
        void keepsRequestedDocument() {
            tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
            when(historyRepository.findTimeline(tutor.getTutorId())).thenReturn(List.of(
                    TutorVerificationHistory.builder().action(TutorVerifAction.APPROVE).build(),
                    TutorVerificationHistory.builder().action(TutorVerifAction.SUBMIT).internalNote(ProfileUpdateTimeline.submitNotes("N2", null,
                            List.of(new ProfileUpdateTimeline.RemovedDocument(UUID.randomUUID(), "Cũ")))).build()));
            service.rejectProfileUpdate(tutor.getTutorId(), new RejectProfileUpdateRequest("Chưa đủ căn cứ"));
            verify(credentialRepository, never()).delete(any());
        }

        @Test
        void noRequest() {
            tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
            assertThrows(VerificationException.class,
                    () -> service.rejectProfileUpdate(tutor.getTutorId(), new RejectProfileUpdateRequest("x")));
        }
    }

    /** Kiểm tra mã lỗi của VerificationException rồi trả lại chính lỗi đó để kiểm tra tiếp. */
    static VerificationException withCode(String code, VerificationException e) {
        assertEquals(code, e.getCode());
        return e;
    }
}
