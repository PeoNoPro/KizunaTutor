package com.kizuna.features.verification;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.TutorState;
import com.kizuna.core.entity.User;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.core.util.PhoneNumbers;
import com.kizuna.features.verification.dto.request.SubmitProfileUpdateRequest;
import com.kizuna.features.verification.dto.request.SubmitVerificationRequest;
import com.kizuna.features.verification.dto.request.UpdateVerificationProfileRequest;
import com.kizuna.features.verification.dto.response.TutorVerificationResponse;
import com.kizuna.features.verification.entity.*;
import com.kizuna.features.verification.repository.TutorCredentialRepository;
import com.kizuna.features.verification.repository.TutorVerificationHistoryRepository;
import com.kizuna.features.verification.repository.VerificationTutorRepository;
import com.kizuna.features.verification.service.*;
import com.kizuna.features.verification.service.impl.TutorVerificationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của TutorVerificationService (FE-03, FE-16, FE-17). */
class TutorVerificationServiceUnitTest {


    VerificationTutorRepository tutorRepository;
    TutorCredentialRepository credentialRepository;
    TutorVerificationHistoryRepository historyRepository;
    VerificationDocumentStorage storage;
    UserRepository userRepository;
    TutorVerificationServiceImpl service;

    final UUID userId = UUID.randomUUID();
    Tutor tutor;
    final List<TutorCredential> credentials = new ArrayList<>();
    final Set<UUID> missingFiles = new HashSet<>();

    @BeforeEach
    void setUp() {
        tutorRepository = mock(VerificationTutorRepository.class);
        credentialRepository = mock(TutorCredentialRepository.class);
        historyRepository = mock(TutorVerificationHistoryRepository.class);
        storage = mock(VerificationDocumentStorage.class);
        userRepository = mock(UserRepository.class);
        CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
        User user = User.builder().userId(userId).email("gs@kizuna.test").fullName("Nguyễn Gia Sư").build();
        tutor = Tutor.builder().tutorId(UUID.randomUUID()).user(user)
                .verificationStatus(TutorVerificationStatus.UNVERIFIED).tutorState(TutorState.DRAFT_PROFILE).build();
        when(currentUser.requireCurrentUser()).thenReturn(user);
        when(tutorRepository.findLockedByUserId(userId)).thenReturn(Optional.of(tutor));
        when(tutorRepository.findWithUserByUserId(userId)).thenReturn(Optional.of(tutor));
        when(credentialRepository.findByTutor_TutorIdOrderByUploadedAtAsc(any())).thenReturn(credentials);
        when(historyRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(storage.availableIds(any())).thenAnswer(inv -> {
            Collection<TutorCredential> list = inv.getArgument(0);
            Set<UUID> ids = new HashSet<>();
            list.stream().map(TutorCredential::getCredentialId).filter(id -> !missingFiles.contains(id)).forEach(ids::add);
            return ids;
        });
        when(storage.contentType(any())).thenReturn("application/pdf");
        VerificationStateMachine stateMachine = new VerificationStateMachine(historyRepository, credentialRepository);
        VerificationViewAssembler assembler = new VerificationViewAssembler(credentialRepository, historyRepository, storage);
        service = new TutorVerificationServiceImpl(tutorRepository, credentialRepository, storage, stateMachine,
                assembler, currentUser, historyRepository);
        service.setUserRepository(userRepository);
    }

    // ---------- dữ liệu mẫu ----------

    static LocalDate today() {
        return LocalDate.now(VerificationViewAssembler.ZONE);
    }

    void fillCompleteProfile() {
        tutor.setPhone("0905123456");
        tutor.setDateOfBirth(LocalDate.of(1995, 4, 12));
        tutor.setAddress("Đà Nẵng");
        tutor.setBio("Tôi có kinh nghiệm dạy tiếng Nhật cho người mới bắt đầu.");
        tutor.setHighestJlptLevel("N2");
    }

    TutorCredential addDocument(CredentialType type, TutorCredentialStatus status) {
        TutorCredential c = TutorCredential.builder().credentialId(UUID.randomUUID()).tutor(tutor).credentialType(type)
                .title(type.name()).storageKey(UUID.randomUUID() + ".pdf").verifiedStatus(status).build();
        credentials.add(c);
        when(credentialRepository.findByCredentialIdAndTutor_TutorId(c.getCredentialId(), tutor.getTutorId()))
                .thenReturn(Optional.of(c));
        return c;
    }

    TutorCredential addDocument(CredentialType type) {
        return addDocument(type, TutorCredentialStatus.PENDING);
    }

    void addRequiredDocuments() {
        addDocument(CredentialType.IDENTITY_DOCUMENT);
        addDocument(CredentialType.IDENTITY_DOCUMENT);
        addDocument(CredentialType.JLPT_CERTIFICATE);
    }

    void approve() {
        fillCompleteProfile();
        tutor.setVerificationStatus(TutorVerificationStatus.APPROVED);
        tutor.setTutorState(TutorState.APPROVED_UNPAID);
    }

    void rejectedAgo(Duration ago) {
        tutor.setVerificationStatus(TutorVerificationStatus.REJECTED);
        TutorVerificationHistory rejection = TutorVerificationHistory.builder().tutor(tutor)
                .action(TutorVerifAction.REJECT).createdAt(OffsetDateTime.now().minus(ago)).build();
        when(historyRepository.findFirstByTutor_TutorIdAndActionInOrderByCreatedAtDesc(eq(tutor.getTutorId()), any()))
                .thenReturn(Optional.of(rejection));
    }

    static MockMultipartFile pdf(byte[] content) {
        return new MockMultipartFile("file", "giay-to.pdf", "application/pdf", content);
    }

    static byte[] pdfBytes() {
        return "%PDF-1.4 %%EOF".getBytes(StandardCharsets.US_ASCII);
    }

    void storageAcceptsFile(byte[] content) {
        when(storage.validate(any())).thenReturn(new VerificationDocumentStorage.ValidatedDocument(UUID.randomUUID() + ".pdf", content));
        when(credentialRepository.save(any())).thenAnswer(inv -> {
            TutorCredential c = inv.getArgument(0);
            if (c.getCredentialId() == null) c.setCredentialId(UUID.randomUUID());
            return c;
        });
    }

    static UpdateVerificationProfileRequest.UpdateVerificationProfileRequestBuilder profile() {
        return UpdateVerificationProfileRequest.builder();
    }

    // =====================================================================================

    @Nested
    class GetMyVerification {

        @Test
        void newProfileIsEditableAndListsMissingItems() {
            TutorVerificationResponse view = service.getMyVerification();
            assertEquals("UNVERIFIED", view.getStatus());
            assertTrue(view.getEditable());
            assertFalse(view.getMissingRequirements().isEmpty());
        }

        @Test
        void pendingProfileIsReadOnly() {
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            TutorVerificationResponse view = service.getMyVerification();
            assertEquals("Đang chờ thẩm định", view.getStatusLabel());
            assertFalse(view.getEditable());
        }

        @Test
        void rejectedProfileShowsResubmitTime() {
            rejectedAgo(Duration.ofDays(2));
            TutorVerificationResponse view = service.getMyVerification();
            assertFalse(view.getEditable());
            assertNotNull(view.getResubmitAvailableAt());
            assertTrue(view.getMissingRequirements().isEmpty());
        }

        @Test
        void rejectedProfileReopensAfterThreeDays() {
            rejectedAgo(Duration.ofDays(3).plusMinutes(1));
            assertTrue(service.getMyVerification().getEditable());
        }

        @Test
        void phoneFallsBackToAccountPhone() {
            tutor.getUser().setPhone("0988777666");
            assertEquals("0988777666", service.getMyVerification().getProfile().getPhone());
        }

        @Test
        void missingTutorProfileIsNotFound() {
            when(tutorRepository.findWithUserByUserId(userId)).thenReturn(Optional.empty());
            when(tutorRepository.findLockedByUserId(userId)).thenReturn(Optional.empty());
            assertEquals("NOT_FOUND", assertThrows(VerificationException.class, () -> service.getMyVerification()).getCode());
        }
    }

    @Nested
    class UpdateProfile {

        @Test
        void draftIsSaved() {
            TutorVerificationResponse r = service.updateProfile(profile().fullName(" Trần Văn B ").phone("0905123456").build());
            assertEquals("Trần Văn B", tutor.getUser().getFullName());
            assertEquals("0905123456", tutor.getPhone());
            assertEquals(TutorVerificationServiceImpl.MSG_SAVED, r.getMessage());
            verify(historyRepository, never()).save(any());
        }

        @Test
        void turningEighteenTodayIsAccepted() {
            LocalDate dob = today().minusYears(18);
            service.updateProfile(profile().dateOfBirth(dob).build());
            assertEquals(dob, tutor.getDateOfBirth());
        }

        @Test
        void oneDayShortOfEighteenIsRejected() {
            VerificationException ex = assertThrows(VerificationException.class,
                    () -> service.updateProfile(profile().dateOfBirth(today().minusYears(18).plusDays(1)).build()));
            assertEquals("Gia sư cần đủ 18 tuổi trở lên.", ex.getFields().get("dateOfBirth"));
            verify(tutorRepository, never()).save(any());
        }

        @Test
        void phoneOfAnotherAccountIsRejected() {
            when(userRepository.existsOtherActiveUserWithPhone("0905123456", userId)).thenReturn(true);
            VerificationException ex = assertThrows(VerificationException.class,
                    () -> service.updateProfile(profile().phone("0905123456").build()));
            assertEquals(PhoneNumbers.TAKEN_MESSAGE, ex.getFields().get("phone"));
            assertNull(tutor.getPhone());
        }

        @Test
        void pendingProfileIsLocked() {
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            assertEquals("VERIFICATION_LOCKED", assertThrows(VerificationException.class,
                    () -> service.updateProfile(new UpdateVerificationProfileRequest())).getCode());
        }

        @Test
        void approvedTutorSavesExpertiseOnly() {
            approve();
            TutorVerificationResponse r = service.updateProfile(profile().phone("0911222333").highestJlptLevel("N1")
                    .bio("Giới thiệu mới đủ dài hơn hai mươi ký tự.").experienceYears(6).build());
            assertEquals((short) 6, tutor.getExperienceYears());
            assertEquals("0905123456", tutor.getPhone());
            assertEquals("N2", tutor.getHighestJlptLevel());
            assertEquals(TutorVerificationServiceImpl.MSG_APPROVED_SAVED, r.getMessage());
        }

        @Test
        void nameWithDigitsIsRejected() {
            VerificationException ex = assertThrows(VerificationException.class,
                    () -> service.updateProfile(profile().fullName("Nguyen123").build()));
            assertEquals(VerificationViewAssembler.MSG_NAME_LETTERS, ex.getFields().get("fullName"));
        }
    }

    @Nested
    class AddDocument {

        @Test
        void validDocumentIsSaved() {
            byte[] content = pdfBytes();
            storageAcceptsFile(content);
            var response = service.addDocument("IDENTITY_DOCUMENT", "CCCD", pdf(content));
            ArgumentCaptor<TutorCredential> saved = ArgumentCaptor.forClass(TutorCredential.class);
            verify(credentialRepository).save(saved.capture());
            assertEquals(TutorCredentialStatus.PENDING, saved.getValue().getVerifiedStatus());
            verify(storage).saveContent(eq(saved.getValue().getCredentialId()), any(), eq(content));
            assertTrue(response.isFileAvailable());
        }

        @Test
        void titleOf150CharactersIsAccepted() {
            storageAcceptsFile(pdfBytes());
            String title = "T".repeat(150);
            service.addDocument("JLPT_CERTIFICATE", title, pdf(pdfBytes()));
            ArgumentCaptor<TutorCredential> saved = ArgumentCaptor.forClass(TutorCredential.class);
            verify(credentialRepository).save(saved.capture());
            assertEquals(title, saved.getValue().getTitle());
        }

        @Test
        void missingTypeIsRejected() {
            assertEquals("Vui lòng chọn loại giấy tờ.", assertThrows(VerificationException.class,
                    () -> service.addDocument(" ", "CCCD", pdf(pdfBytes()))).getFields().get("type"));
            verify(credentialRepository, never()).save(any());
        }

        @Test
        void blankTitleIsRejected() {
            assertEquals("Vui lòng nhập tên giấy tờ.", assertThrows(VerificationException.class,
                    () -> service.addDocument("IDENTITY_DOCUMENT", "  ", null)).getFields().get("title"));
            verify(storage, never()).validate(any());
        }

        @Test
        void duplicateOfFrontSideIsRejected() {
            TutorCredential front = addDocument(CredentialType.IDENTITY_DOCUMENT);
            front.setTitle("Căn cước công dân - mặt trước");
            byte[] same = "same-image".getBytes(StandardCharsets.US_ASCII);
            when(storage.validate(any())).thenReturn(new VerificationDocumentStorage.ValidatedDocument(UUID.randomUUID() + ".png", same));
            when(storage.findIdentical(any(), eq(same))).thenReturn(Optional.of(front));
            VerificationException ex = assertThrows(VerificationException.class, () -> service.addDocument(
                    "IDENTITY_DOCUMENT", "Căn cước công dân - mặt sau", pdf(same)));
            assertEquals("DUPLICATE_FILE", ex.getCode());
            verify(storage, never()).saveContent(any(), any(), any());
        }

        @Test
        void rejectedProfileCannotAddDocument() {
            rejectedAgo(Duration.ofDays(2));
            assertEquals("VERIFICATION_REJECTED", assertThrows(VerificationException.class,
                    () -> service.addDocument("IDENTITY_DOCUMENT", "CCCD", null)).getCode());
        }
    }

    @Nested
    class UpdateDocument {

        @Test
        void renameKeepsFile() {
            TutorCredential c = addDocument(CredentialType.JLPT_CERTIFICATE);
            when(credentialRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            service.updateDocument(c.getCredentialId(), null, "JLPT N2", null);
            assertEquals("JLPT N2", c.getTitle());
            verify(storage, never()).saveContent(any(), any(), any());
        }

        @Test
        void replaceFileComparesWithOthers() {
            TutorCredential target = addDocument(CredentialType.JLPT_CERTIFICATE);
            TutorCredential other = addDocument(CredentialType.DEGREE);
            when(credentialRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            byte[] content = "new-file".getBytes(StandardCharsets.US_ASCII);
            when(storage.validate(any())).thenReturn(new VerificationDocumentStorage.ValidatedDocument(UUID.randomUUID() + ".pdf", content));
            service.updateDocument(target.getCredentialId(), null, null, pdf(content));
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Collection<TutorCredential>> compared = ArgumentCaptor.forClass(Collection.class);
            verify(storage).findIdentical(compared.capture(), eq(content));
            assertEquals(List.of(other), List.copyOf(compared.getValue()));
            verify(storage).saveContent(any(), any(), eq(content));
        }

        @Test
        void changeType() {
            TutorCredential c = addDocument(CredentialType.JLPT_CERTIFICATE);
            when(credentialRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            service.updateDocument(c.getCredentialId(), "DEGREE", null, null);
            assertEquals(CredentialType.DEGREE, c.getCredentialType());
        }

        @Test
        void verifiedDocumentCannotChange() {
            approve();
            TutorCredential verified = addDocument(CredentialType.JLPT_CERTIFICATE, TutorCredentialStatus.VERIFIED);
            assertEquals("DOCUMENT_VERIFIED", assertThrows(VerificationException.class,
                    () -> service.updateDocument(verified.getCredentialId(), "DEGREE", null, null)).getCode());
        }

        @Test
        void unknownDocumentIsNotFound() {
            assertEquals("NOT_FOUND", assertThrows(VerificationException.class,
                    () -> service.updateDocument(UUID.randomUUID(), null, "x", null)).getCode());
        }

        @Test
        void pendingProfileIsLocked() {
            TutorCredential c = addDocument(CredentialType.JLPT_CERTIFICATE);
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            assertEquals("VERIFICATION_LOCKED", assertThrows(VerificationException.class,
                    () -> service.updateDocument(c.getCredentialId(), null, "x", null)).getCode());
        }
    }

    @Nested
    class RemoveDocument {

        @Test
        void pendingDocumentIsDeleted() {
            TutorCredential c = addDocument(CredentialType.DEGREE);
            service.removeDocument(c.getCredentialId());
            verify(credentialRepository).delete(c);
            verify(storage).deleteLegacyAfterCommit(c.getStorageKey());
        }

        @Test
        void approvedTutorRemovesNewDocument() {
            approve();
            TutorCredential fresh = addDocument(CredentialType.JLPT_CERTIFICATE, TutorCredentialStatus.PENDING);
            service.removeDocument(fresh.getCredentialId());
            verify(credentialRepository).delete(fresh);
        }

        @Test
        void verifiedDocumentCannotBeRemoved() {
            approve();
            TutorCredential verified = addDocument(CredentialType.JLPT_CERTIFICATE, TutorCredentialStatus.VERIFIED);
            assertEquals("DOCUMENT_VERIFIED", assertThrows(VerificationException.class,
                    () -> service.removeDocument(verified.getCredentialId())).getCode());
            verify(credentialRepository, never()).delete(any());
        }

        @Test
        void unknownDocumentIsNotFound() {
            assertEquals("NOT_FOUND", assertThrows(VerificationException.class,
                    () -> service.removeDocument(UUID.randomUUID())).getCode());
        }

        @Test
        void pendingProfileIsLocked() {
            TutorCredential c = addDocument(CredentialType.DEGREE);
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            withCode("VERIFICATION_LOCKED", assertThrows(VerificationException.class, () -> service.removeDocument(c.getCredentialId())));
            verify(credentialRepository, never()).delete(any());
        }

        @Test
        void rejectedProfileIsLocked() {
            rejectedAgo(Duration.ofDays(2));
            assertEquals("VERIFICATION_REJECTED", assertThrows(VerificationException.class,
                    () -> service.removeDocument(UUID.randomUUID())).getCode());
        }
    }

    @Nested
    class LoadMyDocumentFile {

        @Test
        void ownDocumentIsReturned() {
            TutorCredential c = addDocument(CredentialType.JLPT_CERTIFICATE);
            c.setTitle("JLPT N2");
            when(storage.load(c)).thenReturn(Optional.of(pdfBytes()));
            DocumentFile file = service.loadMyDocumentFile(c.getCredentialId());
            assertArrayEquals(pdfBytes(), file.content());
            assertEquals("application/pdf", file.contentType());
            assertTrue(file.fileName().startsWith("JLPT N2"));
        }

        @Test
        void missingFileIsNotFound() {
            TutorCredential c = addDocument(CredentialType.JLPT_CERTIFICATE);
            when(storage.load(c)).thenReturn(Optional.empty());
            assertEquals("NOT_FOUND", assertThrows(VerificationException.class,
                    () -> service.loadMyDocumentFile(c.getCredentialId())).getCode());
        }

        @Test
        void otherTutorsDocumentIsNotFound() {
            assertEquals("NOT_FOUND", assertThrows(VerificationException.class,
                    () -> service.loadMyDocumentFile(UUID.randomUUID())).getCode());
        }

        @Test
        void noTutorProfileIsNotFound() {
            when(tutorRepository.findWithUserByUserId(userId)).thenReturn(Optional.empty());
            withCode("NOT_FOUND", assertThrows(VerificationException.class, () -> service.loadMyDocumentFile(UUID.randomUUID())));
        }

        @Test
        void viewingAllowedWhilePending() {
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            TutorCredential c = addDocument(CredentialType.IDENTITY_DOCUMENT);
            when(storage.load(c)).thenReturn(Optional.of(pdfBytes()));
            assertNotNull(service.loadMyDocumentFile(c.getCredentialId()));
        }
    }

    @Nested
    class Submit {

        @Test
        void completeProfileIsSubmitted() {
            fillCompleteProfile();
            addRequiredDocuments();
            TutorVerificationResponse r = service.submit(new SubmitVerificationRequest(true));
            assertEquals(TutorVerificationStatus.PENDING, tutor.getVerificationStatus());
            assertFalse(r.getEditable());
            assertEquals(TutorVerificationServiceImpl.MSG_SUBMITTED, r.getMessage());
            ArgumentCaptor<TutorVerificationHistory> h = ArgumentCaptor.forClass(TutorVerificationHistory.class);
            verify(historyRepository).save(h.capture());
            assertEquals(TutorVerifAction.SUBMIT, h.getValue().getAction());
        }

        @Test
        void commitmentRequired() {
            fillCompleteProfile();
            addRequiredDocuments();
            assertEquals("COMMITMENT_REQUIRED", assertThrows(VerificationException.class,
                    () -> service.submit(new SubmitVerificationRequest(false))).getCode());
        }

        @Test
        void incompleteProfileIsRejected() {
            addDocument(CredentialType.JLPT_CERTIFICATE);
            VerificationException ex = assertThrows(VerificationException.class, () -> service.submit(new SubmitVerificationRequest(true)));
            assertEquals("SUBMISSION_INCOMPLETE", ex.getCode());
            assertEquals(List.of(VerificationLabels.MISSING_IDENTITY), ex.getMissingDocuments());
            assertEquals(TutorVerificationStatus.UNVERIFIED, tutor.getVerificationStatus());
        }

        @Test
        void japaneseCertificateRequired() {
            fillCompleteProfile();
            addDocument(CredentialType.IDENTITY_DOCUMENT);
            addDocument(CredentialType.IDENTITY_DOCUMENT);
            assertEquals(List.of(VerificationLabels.MISSING_JAPANESE), withCode("SUBMISSION_INCOMPLETE", assertThrows(VerificationException.class,
                    () -> service.submit(new SubmitVerificationRequest(true)))).getMissingDocuments());
        }

        @Test
        void bioOf19CharactersBlocks() {
            fillCompleteProfile();
            tutor.setBio("a".repeat(19));
            addRequiredDocuments();
            assertEquals(Set.of("bio"), withCode("SUBMISSION_INCOMPLETE", assertThrows(VerificationException.class,
                    () -> service.submit(new SubmitVerificationRequest(true)))).getFields().keySet());
        }

        @Test
        void rejectedProfileWaitsThreeDays() {
            rejectedAgo(Duration.ofDays(2));
            assertEquals("VERIFICATION_REJECTED", assertThrows(VerificationException.class,
                    () -> service.submit(new SubmitVerificationRequest(true))).getCode());
            verify(historyRepository, never()).save(any());
        }

        @Test
        void phoneTakenMeanwhile() {
            fillCompleteProfile();
            addRequiredDocuments();
            when(tutorRepository.existsOtherTutorWithPhone("0905123456", tutor.getTutorId())).thenReturn(true);
            assertEquals(PhoneNumbers.TAKEN_MESSAGE, assertThrows(VerificationException.class,
                    () -> service.submit(new SubmitVerificationRequest(true))).getFields().get("phone"));
        }
    }

    @Nested
    class SubmitProfileUpdate {

        @Test
        void jlptChangeIsRequested() {
            approve();
            TutorVerificationResponse r = service.submitProfileUpdate(new SubmitProfileUpdateRequest("n1", " Đã đỗ N1 "));
            ArgumentCaptor<TutorVerificationHistory> h = ArgumentCaptor.forClass(TutorVerificationHistory.class);
            verify(historyRepository).save(h.capture());
            assertTrue(ProfileUpdateTimeline.isUpdateRow(h.getValue()));
            assertEquals("Đã đỗ N1", h.getValue().getFeedback());
            assertEquals("N2", tutor.getHighestJlptLevel());
            assertEquals(TutorVerificationServiceImpl.MSG_UPDATE_SUBMITTED, r.getMessage());
        }

        @Test
        void noChangesRejected() {
            approve();
            addDocument(CredentialType.JLPT_CERTIFICATE, TutorCredentialStatus.VERIFIED);
            assertEquals(TutorVerificationServiceImpl.MSG_NO_CHANGES, assertThrows(VerificationException.class,
                    () -> service.submitProfileUpdate(new SubmitProfileUpdateRequest("N2", null))).getMessage());
        }

        @Test
        void noteOf1000CharactersAccepted() {
            approve();
            service.submitProfileUpdate(new SubmitProfileUpdateRequest("N1", "g".repeat(1000)));
            ArgumentCaptor<TutorVerificationHistory> h = ArgumentCaptor.forClass(TutorVerificationHistory.class);
            verify(historyRepository).save(h.capture());
            assertEquals(1000, h.getValue().getFeedback().length());
        }

        @Test
        void invalidJlptRejected() {
            approve();
            assertTrue(assertThrows(VerificationException.class,
                    () -> service.submitProfileUpdate(new SubmitProfileUpdateRequest("N6", null))).getFields().containsKey("highestJlptLevel"));
        }

        @Test
        void removingOneIdSideRejected() {
            approve();
            TutorCredential front = addDocument(CredentialType.IDENTITY_DOCUMENT, TutorCredentialStatus.VERIFIED);
            addDocument(CredentialType.IDENTITY_DOCUMENT, TutorCredentialStatus.VERIFIED);
            addDocument(CredentialType.JLPT_CERTIFICATE, TutorCredentialStatus.VERIFIED);
            assertEquals(TutorVerificationServiceImpl.MSG_REMOVE_KEEPS_REQUIRED, assertThrows(VerificationException.class,
                    () -> service.submitProfileUpdate(new SubmitProfileUpdateRequest(null, null, List.of(front.getCredentialId())))).getMessage());
        }

        @Test
        void unapprovedTutorRejected() {
            tutor.setVerificationStatus(TutorVerificationStatus.PENDING);
            assertEquals("VERIFICATION_LOCKED", assertThrows(VerificationException.class,
                    () -> service.submitProfileUpdate(new SubmitProfileUpdateRequest("N1", null))).getCode());
        }
    }

    /** Kiểm tra mã lỗi của VerificationException rồi trả lại chính lỗi đó để kiểm tra tiếp. */
    static VerificationException withCode(String code, VerificationException e) {
        assertEquals(code, e.getCode());
        return e;
    }
}
