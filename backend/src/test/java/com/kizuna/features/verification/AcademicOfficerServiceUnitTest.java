package com.kizuna.features.verification;

import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.core.util.PhoneNumbers;
import com.kizuna.features.verification.dto.request.UpdateOfficerProfileRequest;
import com.kizuna.features.verification.dto.response.OfficerProfileResponse;
import com.kizuna.features.verification.dto.response.ReviewRecordResponse;
import com.kizuna.features.verification.entity.RejectionReason;
import com.kizuna.features.verification.entity.TutorVerifAction;
import com.kizuna.features.verification.entity.TutorVerificationHistory;
import com.kizuna.features.verification.repository.TutorVerificationHistoryRepository;
import com.kizuna.features.verification.service.AcademicOfficerService;
import com.kizuna.features.verification.service.CurrentUserProvider;
import com.kizuna.features.verification.service.VerificationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của AcademicOfficerService (lịch sử xét duyệt, hồ sơ cá nhân học vụ). */
class AcademicOfficerServiceUnitTest {


    TutorVerificationHistoryRepository historyRepository;
    UserRepository userRepository;
    AcademicOfficerService service;
    User officer;

    @BeforeEach
    void setUp() {
        historyRepository = mock(TutorVerificationHistoryRepository.class);
        userRepository = mock(UserRepository.class);
        CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
        officer = User.builder().userId(UUID.randomUUID()).email("hv@kizuna.test").fullName("Cán bộ A").phone("0911111111").build();
        when(currentUser.requireCurrentUser()).thenReturn(officer);
        when(userRepository.findById(officer.getUserId())).thenReturn(Optional.of(officer));
        when(historyRepository.searchDecisions(any(), anyString(), any())).thenReturn(Page.empty());
        service = new AcademicOfficerService(historyRepository, userRepository, currentUser);
    }

    @SuppressWarnings("unchecked")
    Collection<TutorVerifAction> searchedActions() {
        ArgumentCaptor<Collection<TutorVerifAction>> c = ArgumentCaptor.forClass(Collection.class);
        verify(historyRepository).searchDecisions(c.capture(), anyString(), any(Pageable.class));
        return c.getValue();
    }

    TutorVerificationHistory decision(TutorVerifAction action, User by) {
        Tutor tutor = Tutor.builder().tutorId(UUID.randomUUID()).highestJlptLevel("N2")
                .user(User.builder().userId(UUID.randomUUID()).fullName("Gia sư B").email("gs@kizuna.test").build()).build();
        return TutorVerificationHistory.builder().historyId(UUID.randomUUID()).tutor(tutor).action(action).officer(by).build();
    }

    UpdateOfficerProfileRequest req(String name, String phone) {
        UpdateOfficerProfileRequest r = new UpdateOfficerProfileRequest();
        r.setFullName(name);
        r.setPhone(phone);
        return r;
    }

    @Nested
    class GetReviewHistory {

        @Test
        void allDecisions() {
            service.getReviewHistory("ALL", null, null, null);
            assertEquals(Set.of(TutorVerifAction.APPROVE, TutorVerifAction.REJECT, TutorVerifAction.REQUEST_INFO), Set.copyOf(searchedActions()));
        }

        @Test
        void singleDecision() {
            service.getReviewHistory("reject", null, null, null);
            assertEquals(Set.of(TutorVerifAction.REJECT), Set.copyOf(searchedActions()));
        }

        @Test
        void rowMapping() {
            TutorVerificationHistory h = decision(TutorVerifAction.REJECT, officer);
            h.setReasonCode(RejectionReason.INFORMATION_MISMATCH);
            when(historyRepository.searchDecisions(any(), anyString(), any())).thenReturn(new PageImpl<>(List.of(h)));
            ReviewRecordResponse r = service.getReviewHistory("ALL", null, 0, 10).getContent().get(0);
            assertEquals("Gia sư B", r.getTutorName());
            assertEquals("REJECT", r.getAction());
            assertNotNull(r.getReasonLabel());
            assertTrue(r.isMine());
        }

        @Test
        void otherOfficer() {
            User other = User.builder().userId(UUID.randomUUID()).fullName("Cán bộ C").build();
            when(historyRepository.searchDecisions(any(), anyString(), any()))
                    .thenReturn(new PageImpl<>(List.of(decision(TutorVerifAction.APPROVE, other))));
            ReviewRecordResponse r = service.getReviewHistory("ALL", null, 0, 10).getContent().get(0);
            assertFalse(r.isMine());
            assertEquals("Cán bộ C", r.getOfficerName());
        }

        @Test
        void pageSizeCapped() {
            service.getReviewHistory("ALL", "  ", 0, 500);
            ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
            ArgumentCaptor<String> pattern = ArgumentCaptor.forClass(String.class);
            verify(historyRepository).searchDecisions(any(), pattern.capture(), page.capture());
            assertEquals(50, page.getValue().getPageSize());
            assertEquals("", pattern.getValue());
        }

        @Test
        void keywordTooLong() {
            assertEquals("Từ khóa tìm kiếm tối đa 100 ký tự.", assertThrows(VerificationException.class,
                    () -> service.getReviewHistory("ALL", "x".repeat(101), 0, 10)).getFields().get("keyword"));
        }

        @Test
        void submitIsNotADecision() {
            assertEquals("Loại quyết định không hợp lệ.", assertThrows(VerificationException.class,
                    () -> service.getReviewHistory("SUBMIT", null, 0, 10)).getFields().get("action"));
        }
    }

    @Nested
    class GetProfile {

        @Test
        void profile() {
            OfficerProfileResponse p = service.getProfile();
            assertEquals("Cán bộ A", p.getFullName());
            assertEquals("hv@kizuna.test", p.getEmail());
        }

        @Test
        void roleLabel() {
            assertEquals("Cán bộ học vụ", service.getProfile().getRoleLabel());
        }

        @Test
        void phone() {
            assertEquals("0911111111", service.getProfile().getPhone());
        }

        @Test
        void noStatus() {
            officer.setAccountStatus(null);
            assertNull(service.getProfile().getAccountStatus());
        }

        @Test
        void userGone() {
            when(userRepository.findById(officer.getUserId())).thenReturn(Optional.empty());
            assertEquals("UNAUTHENTICATED", assertThrows(VerificationException.class, () -> service.getProfile()).getCode());
        }
    }

    @Nested
    class UpdateProfile {

        @Test
        void saves() {
            Map<String, Object> r = service.updateProfile(req("  Nguyễn Văn B  ", "0912345678"));
            assertEquals("Nguyễn Văn B", officer.getFullName());
            assertEquals("0912345678", officer.getPhone());
            assertEquals(AcademicOfficerService.MSG_PROFILE_UPDATED, r.get("message"));
            verify(userRepository).save(officer);
        }

        @Test
        void clearsPhone() {
            service.updateProfile(req("Cán bộ A", ""));
            assertNull(officer.getPhone());
        }

        @Test
        void nameRequired() {
            assertEquals("Vui lòng nhập họ và tên.", assertThrows(VerificationException.class,
                    () -> service.updateProfile(req(" ", null))).getFields().get("fullName"));
            verify(userRepository, never()).save(any());
        }

        @Test
        void name100Accepted() {
            service.updateProfile(req("a".repeat(100), null));
            assertEquals(100, officer.getFullName().length());
        }

        @Test
        void name101Rejected() {
            assertEquals("Họ và tên tối đa 100 ký tự.", assertThrows(VerificationException.class,
                    () -> service.updateProfile(req("a".repeat(101), null))).getFields().get("fullName"));
        }

        @Test
        void invalidPhone() {
            assertEquals("Số điện thoại không hợp lệ (ví dụ 0912345678).", assertThrows(VerificationException.class,
                    () -> service.updateProfile(req("Cán bộ A", "12345"))).getFields().get("phone"));
        }

        @Test
        void phoneTaken() {
            when(userRepository.existsOtherActiveUserWithPhone("0912345678", officer.getUserId())).thenReturn(true);
            assertEquals(PhoneNumbers.TAKEN_MESSAGE, assertThrows(VerificationException.class,
                    () -> service.updateProfile(req("Cán bộ A", "0912345678"))).getFields().get("phone"));
            verify(userRepository, never()).save(any());
        }
    }
}
