package com.kizuna.features.classroom;

import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.repository.LearnerRepository;
import com.kizuna.features.classroom.dto.ClassroomDeliveryRequest;
import com.kizuna.features.classroom.dto.ClassroomSummaryResponse;
import com.kizuna.features.classroom.entity.ClassDeliveryRequest;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.repository.ClassDeliveryRequestRepository;
import com.kizuna.features.classroom.repository.ClassScheduleRepository;
import com.kizuna.features.classroom.repository.LearningMaterialRepository;
import com.kizuna.features.classroom.repository.LearningSpaceRepository;
import com.kizuna.features.classroom.service.impl.ClassroomServiceImpl;
import com.kizuna.features.classroom.util.ClassScheduleRules;
import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.payment.entity.TutorMembershipStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kizuna.features.classroom.ClassroomTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Đổi hình thức học: sang học trực tiếp / đổi địa điểm phải chờ học viên đồng ý (24 giờ);
 * sang online / đổi link áp dụng ngay. Repository đề nghị dùng danh sách trong bộ nhớ.
 */
class ClassDeliveryRequestTest {

    private LearningSpaceRepository spaces;
    private ClassroomServiceImpl service;
    private NotificationEvents events;
    private final List<ClassDeliveryRequest> store = new ArrayList<>();

    private Tutor tutor;
    private Learner learner;
    private LearningSpace space;

    @BeforeEach
    void setUp() {
        spaces = mock(LearningSpaceRepository.class);
        ClassScheduleRepository schedules = mock(ClassScheduleRepository.class);
        var cal = calendar(spaces, schedules);
        service = new ClassroomServiceImpl(spaces, mock(LearningMaterialRepository.class), mock(LearnerRepository.class),
                schedules, new ClassScheduleRules(schedules, cal), cal);
        service.setDeliveryRequestRepository(fakeRepository());
        events = mock(NotificationEvents.class);
        ReflectionTestUtils.setField(service, "notificationEvents", events);

        tutor = tutor(TutorMembershipStatus.PREMIUM);
        learner = learner();
        space = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        space.setLearningMode("ONLINE");
        space.setMeetingLink("https://meet.google.com/abc-defg-hij");
        when(spaces.findWithParticipantsBySpaceId(space.getSpaceId())).thenReturn(Optional.of(space));
        when(spaces.save(any(LearningSpace.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private ClassDeliveryRequestRepository fakeRepository() {
        ClassDeliveryRequestRepository repo = mock(ClassDeliveryRequestRepository.class);
        when(repo.save(any(ClassDeliveryRequest.class))).thenAnswer(inv -> {
            ClassDeliveryRequest r = inv.getArgument(0);
            if (r.getRequestId() == null) {
                r.setRequestId(UUID.randomUUID());
                r.setCreatedAt(OffsetDateTime.now().plusNanos(store.size()));
                store.add(r);
            }
            return r;
        });
        when(repo.findFirstBySpace_SpaceIdAndStatus(any(), any())).thenAnswer(inv -> store.stream()
                .filter(r -> r.getSpace().getSpaceId().equals(inv.getArgument(0)) && r.getStatus().equals(inv.getArgument(1)))
                .findFirst());
        when(repo.findFirstBySpace_SpaceIdOrderByCreatedAtDesc(any())).thenAnswer(inv -> store.stream()
                .filter(r -> r.getSpace().getSpaceId().equals(inv.getArgument(0)))
                .max(Comparator.comparing(ClassDeliveryRequest::getCreatedAt)));
        when(repo.findPendingExpiredBefore(any())).thenAnswer(inv -> store.stream()
                .filter(r -> r.getStatus().equals(ClassDeliveryRequest.PENDING)
                        && r.getExpiresAt().isBefore(inv.getArgument(0))).toList());
        when(repo.findPendingOfInactiveSpaces(any())).thenAnswer(inv -> store.stream()
                .filter(r -> r.getStatus().equals(ClassDeliveryRequest.PENDING)
                        && r.getSpace().getStatus() != LearningSpaceStatus.ACTIVE).toList());
        return repo;
    }

    private ClassroomSummaryResponse proposeOffline(String address) {
        return service.updateDelivery(asTutor(tutor), space.getSpaceId(), new ClassroomDeliveryRequest("OFFLINE", null, address));
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOf(ClassroomException.class)
                .satisfies(e -> assertThat(((ClassroomException) e).getStatus()).isEqualTo(status));
    }

    @Test
    void switchingToOfflineWaitsForLearnerAndClassKeepsOnlineMeanwhile() {
        ClassroomSummaryResponse r = proposeOffline("  12 Trần Duy Hưng, Hà Nội  ");

        assertThat(space.getLearningMode()).isEqualTo("ONLINE");
        assertThat(space.getMeetingLink()).isEqualTo("https://meet.google.com/abc-defg-hij");
        assertThat(r.deliveryChange()).isNotNull();
        assertThat(r.deliveryChange().status()).isEqualTo("PENDING");
        assertThat(r.deliveryChange().locationDetails()).isEqualTo("12 Trần Duy Hưng, Hà Nội");
        assertThat(r.deliveryChange().expiresAt()).isAfter(OffsetDateTime.now().plusHours(23));
        verify(events).publish(argThat(k -> k.contains(":delivery-request:") && k.endsWith(":sent")), eq("CONNECTION"),
                eq("Gia sư đề nghị đổi hình thức học"), argThat(c -> c.contains("12 Trần Duy Hưng")),
                eq("/pages/my-courses/"), eq(List.of(learner.getUser().getUserId())));
    }

    @Test
    void changingAddressOfOfflineClassAlsoNeedsLearnerConsent() {
        space.setLearningMode("OFFLINE");
        space.setMeetingLink(null);
        space.setLocationDetails("Nhà học viên");

        proposeOffline("Thư viện Quốc gia");

        assertThat(space.getLocationDetails()).isEqualTo("Nhà học viên");
        assertThat(store).singleElement().extracting(ClassDeliveryRequest::getStatus).isEqualTo("PENDING");
    }

    @Test
    void onlyOneProposalCanWaitPerClass() {
        proposeOffline("Địa điểm A");
        assertStatus(() -> proposeOffline("Địa điểm B"), HttpStatus.CONFLICT);
        assertThat(store).hasSize(1);
    }

    @Test
    void learnerAcceptsAndClassSwitchesToOfflineTutorNotified() {
        proposeOffline("Địa điểm A");

        ClassroomSummaryResponse r = service.acceptDeliveryChange(asLearner(learner), space.getSpaceId());

        assertThat(r.learningMode()).isEqualTo("OFFLINE");
        assertThat(r.locationDetails()).isEqualTo("Địa điểm A");
        assertThat(r.meetingLink()).isNull();
        assertThat(r.deliveryChange()).isNull();
        assertThat(store.get(0).getStatus()).isEqualTo(ClassDeliveryRequest.ACCEPTED);
        verify(events).publish(argThat(k -> k.endsWith(":accepted")), eq("CONNECTION"), eq("Học viên đồng ý đổi hình thức học"),
                anyString(), eq("/tutor/classrooms"), eq(List.of(tutor.getUser().getUserId())));
    }

    @Test
    void learnerDeclinesWithReasonClassUnchangedTutorSeesReason() {
        proposeOffline("Địa điểm A");
        assertStatus(() -> service.declineDeliveryChange(asLearner(learner), space.getSpaceId(), "   "), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.declineDeliveryChange(asLearner(learner), space.getSpaceId(), "a".repeat(1001)),
                HttpStatus.BAD_REQUEST);

        ClassroomSummaryResponse learnerView = service.declineDeliveryChange(asLearner(learner), space.getSpaceId(), "Nhà em xa quá");

        assertThat(space.getLearningMode()).isEqualTo("ONLINE");
        assertThat(learnerView.deliveryChange()).isNull();
        ClassroomSummaryResponse tutorView = service.getDetail(asTutor(tutor), space.getSpaceId());
        assertThat(tutorView.deliveryChange().status()).isEqualTo("DECLINED");
        assertThat(tutorView.deliveryChange().declineReason()).isEqualTo("Nhà em xa quá");
        verify(events).publish(argThat(k -> k.endsWith(":declined")), eq("CONNECTION"), anyString(),
                argThat(c -> c.contains("Nhà em xa quá")), eq("/tutor/classrooms"), anyList());
    }

    @Test
    void onlyTheLearnerOfTheClassCanReply() {
        proposeOffline("Địa điểm A");
        assertStatus(() -> service.acceptDeliveryChange(asTutor(tutor), space.getSpaceId()), HttpStatus.FORBIDDEN);
        assertStatus(() -> service.acceptDeliveryChange(asLearner(learner()), space.getSpaceId()), HttpStatus.FORBIDDEN);
    }

    @Test
    void tutorWithdrawsProposalAndLearnerIsTold() {
        proposeOffline("Địa điểm A");

        service.withdrawDeliveryChange(asTutor(tutor), space.getSpaceId());

        assertThat(store.get(0).getStatus()).isEqualTo(ClassDeliveryRequest.WITHDRAWN);
        assertStatus(() -> service.acceptDeliveryChange(asLearner(learner), space.getSpaceId()), HttpStatus.CONFLICT);
        assertStatus(() -> service.withdrawDeliveryChange(asTutor(tutor), space.getSpaceId()), HttpStatus.CONFLICT);
        verify(events).publish(argThat(k -> k.endsWith(":withdrawn")), eq("CONNECTION"), anyString(), anyString(),
                eq("/pages/my-courses/"), eq(List.of(learner.getUser().getUserId())));
    }

    @Test
    void switchingToOnlineOrNewLinkAppliesAtOnceAndDropsPendingProposal() {
        proposeOffline("Địa điểm A");

        ClassroomSummaryResponse r = service.updateDelivery(asTutor(tutor), space.getSpaceId(),
                new ClassroomDeliveryRequest("ONLINE", "https://zoom.us/j/123", null));

        assertThat(r.meetingLink()).isEqualTo("https://zoom.us/j/123");
        assertThat(store.get(0).getStatus()).isEqualTo(ClassDeliveryRequest.WITHDRAWN);
        verify(events).publish(argThat(k -> k.contains(":delivery:")), eq("CONNECTION"), eq("Lớp học cập nhật hình thức học"),
                argThat(c -> c.contains("zoom.us") && c.contains("đã được gia sư rút lại")), anyString(), anyList());
    }

    @Test
    void offlineClassSwitchingToOnlineNeedsNoConsent() {
        space.setLearningMode("OFFLINE");
        space.setMeetingLink(null);
        space.setLocationDetails("Nhà học viên");

        ClassroomSummaryResponse r = service.updateDelivery(asTutor(tutor), space.getSpaceId(),
                new ClassroomDeliveryRequest("ONLINE", "https://meet.google.com/x", null));

        assertThat(r.learningMode()).isEqualTo("ONLINE");
        assertThat(r.locationDetails()).isNull();
        assertThat(store).isEmpty();
    }

    @Test
    void unansweredProposalExpiresAfter24HoursAndTutorIsNotified() {
        proposeOffline("Địa điểm A");
        store.get(0).setExpiresAt(OffsetDateTime.now().minusMinutes(1));

        assertStatus(() -> service.acceptDeliveryChange(asLearner(learner), space.getSpaceId()), HttpStatus.CONFLICT);
        assertThat(service.closeStaleDeliveryRequests()).isEqualTo(1);

        assertThat(store.get(0).getStatus()).isEqualTo(ClassDeliveryRequest.EXPIRED);
        assertThat(space.getLearningMode()).isEqualTo("ONLINE");
        verify(events).publish(argThat(k -> k.endsWith(":expired")), eq("CONNECTION"), eq("Đề nghị đổi hình thức học đã hết hạn"),
                anyString(), eq("/tutor/classrooms"), eq(List.of(tutor.getUser().getUserId())));
        // Hết hạn thì gửi được đề nghị mới
        proposeOffline("Địa điểm B");
        assertThat(store).hasSize(2);
    }

    @Test
    void proposalIsCancelledWhenClassEnds() {
        proposeOffline("Địa điểm A");
        space.setStatus(LearningSpaceStatus.COMPLETED);

        assertStatus(() -> service.acceptDeliveryChange(asLearner(learner), space.getSpaceId()), HttpStatus.CONFLICT);
        service.closeStaleDeliveryRequests();

        assertThat(store.get(0).getStatus()).isEqualTo(ClassDeliveryRequest.CANCELLED);
    }

    private void tutorTeaches(String format) {
        var posts = mock(com.kizuna.features.tutor_post.service.TutorPostService.class);
        var post = new com.kizuna.features.tutor_post.entity.TutorPost();
        post.setTeachingFormat(format);
        when(posts.publishedPost(tutor.getTutorId())).thenReturn(Optional.of(post));
        service.setTutorPostService(posts);
    }

    @Test
    void onlineOnlyTutorCannotProposeOfflineButCanChangeLink() {
        tutorTeaches("ONLINE");

        assertStatus(() -> proposeOffline("Địa điểm A"), HttpStatus.BAD_REQUEST);
        assertThat(store).isEmpty();
        ClassroomSummaryResponse r = service.updateDelivery(asTutor(tutor), space.getSpaceId(),
                new ClassroomDeliveryRequest("ONLINE", "https://zoom.us/j/9", null));
        assertThat(r.meetingLink()).isEqualTo("https://zoom.us/j/9");
    }

    @Test
    void offlineOnlyTutorCannotMoveClassOnlineAndBothAllowsEither() {
        space.setLearningMode("OFFLINE");
        space.setMeetingLink(null);
        space.setLocationDetails("Nhà học viên");
        tutorTeaches("OFFLINE");
        assertStatus(() -> service.updateDelivery(asTutor(tutor), space.getSpaceId(),
                new ClassroomDeliveryRequest("ONLINE", "https://meet.google.com/x", null)), HttpStatus.BAD_REQUEST);
        proposeOffline("Thư viện");
        assertThat(store).hasSize(1);

        tutorTeaches("BOTH");
        ClassroomSummaryResponse r = service.updateDelivery(asTutor(tutor), space.getSpaceId(),
                new ClassroomDeliveryRequest("ONLINE", "https://meet.google.com/x", null));
        assertThat(r.learningMode()).isEqualTo("ONLINE");
    }

    @Test
    void resendingTheCurrentAddressChangesNothing() {
        space.setLearningMode("OFFLINE");
        space.setMeetingLink(null);
        space.setLocationDetails("Nhà học viên");

        service.updateDelivery(asTutor(tutor), space.getSpaceId(), new ClassroomDeliveryRequest("OFFLINE", null, " Nhà học viên "));

        assertThat(store).isEmpty();
        verifyNoInteractions(events);
    }
}
