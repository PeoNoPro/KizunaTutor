package com.kizuna.features.classroom;

import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.repository.LearnerRepository;
import com.kizuna.features.classroom.dto.ClassScheduleRequest;
import com.kizuna.features.classroom.dto.ClassroomCreateRequest;
import com.kizuna.features.classroom.dto.ClassroomSummaryResponse;
import com.kizuna.features.classroom.dto.EligibleLearnerResponse;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.repository.ClassScheduleRepository;
import com.kizuna.features.classroom.repository.LearningMaterialRepository;
import com.kizuna.features.classroom.repository.LearningSpaceRepository;
import com.kizuna.features.classroom.service.impl.ClassroomServiceImpl;
import com.kizuna.features.classroom.util.ClassScheduleRules;
import com.kizuna.features.payment.entity.TutorMembershipStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kizuna.features.classroom.ClassroomTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClassroomServiceImplTest {

    private LearningSpaceRepository spaces;
    private LearningMaterialRepository materials;
    private LearnerRepository learners;
    private ClassScheduleRepository schedules;
    private ClassroomServiceImpl service;

    private Tutor tutor;
    private Learner learner;

    @BeforeEach
    void setUp() {
        spaces = mock(LearningSpaceRepository.class);
        materials = mock(LearningMaterialRepository.class);
        learners = mock(LearnerRepository.class);
        schedules = mock(ClassScheduleRepository.class);
        var cal = calendar(spaces, schedules);
        service = new ClassroomServiceImpl(spaces, materials, learners, schedules, new ClassScheduleRules(schedules, cal), cal);
        tutor = tutor(TutorMembershipStatus.PREMIUM);
        learner = learner();
        when(spaces.save(any(LearningSpace.class))).thenAnswer(inv -> {
            LearningSpace s = inv.getArgument(0);
            s.setSpaceId(UUID.randomUUID());
            return s;
        });
    }

    private static final List<ClassScheduleRequest> SLOTS =
            List.of(new ClassScheduleRequest(1, LocalTime.of(19, 0), LocalTime.of(20, 30)));

    private static final LocalDate TODAY = LocalDate.now(ClassScheduleRules.VN_ZONE);
    private static final String LINK = "https://meet.google.com/abc-defg-hij";

    private static ClassroomCreateRequest req(UUID learnerId, String title) {
        return new ClassroomCreateRequest(learnerId, title, SLOTS, TODAY, 24, null, LINK, null);
    }

    private static ClassroomCreateRequest reqWith(UUID learnerId, List<ClassScheduleRequest> slots) {
        return new ClassroomCreateRequest(learnerId, "Lớp", slots, TODAY, 24, null, LINK, null);
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOf(ClassroomException.class)
                .extracting(e -> ((ClassroomException) e).getStatus()).isEqualTo(status);
    }

    private void allowConnection() {
        when(learners.findById(learner.getLearnerId())).thenReturn(Optional.of(learner));
        when(spaces.hasAcceptedConnection(tutor.getTutorId(), learner.getLearnerId())).thenReturn(true);
    }

    // ----- Danh sách lớp -----

    @Test
    void tutorListsOwnClassrooms() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findByTutor_TutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(List.of(s));
        when(materials.countBySpaceIds(List.of(s.getSpaceId()))).thenReturn(List.<Object[]>of(new Object[]{s.getSpaceId(), 2L}));

        List<ClassroomSummaryResponse> result = service.listMine(asTutor(tutor));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).learnerName()).isEqualTo("Học viên B");
        assertThat(result.get(0).canManage()).isTrue();
        assertThat(result.get(0).materialCount()).isEqualTo(2);
        verify(spaces, never()).findByLearner_LearnerIdOrderByCreatedAtDesc(any());
        // Danh sách lớp đếm tài liệu và lấy lịch một lần cho mọi lớp, không truy vấn riêng từng lớp
        verify(materials, never()).countBySpace_SpaceId(any());
        verify(schedules, never()).findBySpace_SpaceIdOrderByDayOfWeekAscStartTimeAsc(any());
    }

    @Test
    void learnerListsOwnClassroomsWithoutManageRight() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findByLearner_LearnerIdOrderByCreatedAtDesc(learner.getLearnerId())).thenReturn(List.of(s));

        List<ClassroomSummaryResponse> result = service.listMine(asLearner(learner));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).tutorName()).isEqualTo("Gia sư A");
        assertThat(result.get(0).canManage()).isFalse();
    }

    @Test
    void expiredMembershipMakesClassroomReadOnly() {
        Tutor expired = tutor(TutorMembershipStatus.EXPIRED);
        expireMembership(expired);
        LearningSpace s = space(expired, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findByTutor_TutorIdOrderByCreatedAtDesc(expired.getTutorId())).thenReturn(List.of(s));

        ClassroomSummaryResponse r = service.listMine(asTutor(expired)).get(0);
        assertThat(r.readOnly()).isTrue();
        assertThat(r.canManage()).isFalse();
    }

    @Test
    void expiredTutorMembershipDoesNotLockTheLearner() {
        // Gia sư hết gói: học viên vẫn học / nộp bài / làm đề (lớp không chỉ xem), chỉ thấy ghi chú gia sư tạm ngưng
        Tutor expired = tutor(TutorMembershipStatus.EXPIRED);
        expireMembership(expired);
        LearningSpace s = space(expired, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findByLearner_LearnerIdOrderByCreatedAtDesc(learner.getLearnerId())).thenReturn(List.of(s));

        ClassroomSummaryResponse r = service.listMine(asLearner(learner)).get(0);
        assertThat(r.readOnly()).isFalse();
        assertThat(r.tutorInactive()).isTrue();
        assertThat(service.isReadOnly(s)).isFalse();
    }

    @Test
    void membershipIsReadFromMembershipServiceNotFromTheTutorColumn() {
        // Cột tutors.membership_status còn ghi PREMIUM nhưng gói đã hết hạn theo bảng gói → coi là hết gói (một nguồn: Service)
        Tutor stale = tutor(TutorMembershipStatus.PREMIUM);
        expireMembership(stale);
        LearningSpace s = space(stale, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findByTutor_TutorIdOrderByCreatedAtDesc(stale.getTutorId())).thenReturn(List.of(s));
        ClassroomSummaryResponse r = service.listMine(asTutor(stale)).get(0);
        assertThat(r.readOnly()).isTrue();
        assertThat(r.tutorInactive()).isTrue();
    }

    @Test
    void listMineChecksTutorMembershipOnceForAllClasses() {
        com.kizuna.features.payment.service.TutorMembershipService ms =
                mock(com.kizuna.features.payment.service.TutorMembershipService.class);
        when(ms.hasActiveMembership(any(), any())).thenReturn(true);
        service.setMembershipService(ms);
        when(spaces.findByTutor_TutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(List.of(
                space(tutor, learner, LearningSpaceStatus.ACTIVE),
                space(tutor, learner, LearningSpaceStatus.ACTIVE),
                space(tutor, learner, LearningSpaceStatus.COMPLETED)));

        List<ClassroomSummaryResponse> list = service.listMine(asTutor(tutor));

        assertThat(list).hasSize(3).allSatisfy(r -> assertThat(r.tutorInactive()).isFalse());
        // Ba lớp cùng một gia sư → chỉ hỏi gói hội viên một lần
        verify(ms, times(1)).hasActiveMembership(eq(tutor.getTutorId()), any());
    }

    @Test
    void openedSpacesKeepOnlyActiveAndCompletedClasses() {
        LearningSpace active = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        LearningSpace done = space(tutor, learner, LearningSpaceStatus.COMPLETED);
        LearningSpace pending = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        LearningSpace closed = space(tutor, learner, LearningSpaceStatus.CLOSED);
        when(spaces.findByTutor_TutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(List.of(active, pending, done, closed));

        assertThat(service.openedSpaces(asTutor(tutor))).containsExactly(active, done);
    }

    /** Gói hội viên của gia sư đã hết hạn theo TutorMembershipService (nguồn duy nhất). */
    private void expireMembership(Tutor t) {
        com.kizuna.features.payment.service.TutorMembershipService ms =
                mock(com.kizuna.features.payment.service.TutorMembershipService.class);
        when(ms.hasActiveMembership(any(), any())).thenAnswer(inv -> !t.getTutorId().equals(inv.getArgument(0)));
        service.setMembershipService(ms);
    }

    // ----- Học viên đủ điều kiện -----

    @Test
    void eligibleLearnersComeFromAcceptedConnections() {
        when(spaces.findEligibleLearnerIds(tutor.getTutorId())).thenReturn(List.of(learner.getLearnerId()));
        when(learners.findAllById(List.of(learner.getLearnerId()))).thenReturn(List.of(learner));

        List<EligibleLearnerResponse> result = service.listEligibleLearners(asTutor(tutor));

        assertThat(result).extracting(EligibleLearnerResponse::learnerId).containsExactly(learner.getLearnerId());
    }

    // ----- Tạo lớp (UC-93) -----

    @Test
    void createNotifiesLearnerWithSessionsAndSchedule() {
        allowConnection();
        var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "notificationEvents", events);

        service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp N4"));

        var content = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(events).publish(argThat(k -> k.startsWith("classroom:") && k.endsWith(":created")), eq("CONNECTION"),
                eq("Gia sư đã tạo lớp học, chờ bạn xác nhận"), content.capture(), eq("/pages/my-courses/"),
                eq(List.of(learner.getUser().getUserId())));
        assertThat(content.getValue()).contains("Lớp N4").contains("24 buổi").contains("19:00–20:30");
    }

    @Test
    void createsPendingConfirmClassroomForConnectedLearner() {
        allowConnection();

        ClassroomSummaryResponse r = service.create(asTutor(tutor), req(learner.getLearnerId(), "  Lớp N4 cấp tốc  "));

        assertThat(r.title()).isEqualTo("Lớp N4 cấp tốc");
        assertThat(r.status()).isEqualTo(LearningSpaceStatus.PENDING_CONFIRM);
        verify(spaces).save(argThat(s -> s.getTutor() == tutor && s.getLearner() == learner
                && s.getStatus() == LearningSpaceStatus.PENDING_CONFIRM));
    }

    @Test
    void rejectsBlankOrTooLongTitle() {
        assertStatus(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "   ")),
                HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "a".repeat(151))),
                HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(asTutor(tutor), req(null, "Lớp")), HttpStatus.BAD_REQUEST);
        verify(spaces, never()).save(any());
    }

    @Test
    void acceptsTitleOfExactly150Chars() {
        allowConnection();
        ClassroomSummaryResponse r = service.create(asTutor(tutor), req(learner.getLearnerId(), "a".repeat(150)));
        assertThat(r.title()).hasSize(150);
    }

    @Test
    void rejectsLearnerWithoutAcceptedConnection() {
        when(learners.findById(learner.getLearnerId())).thenReturn(Optional.of(learner));
        when(spaces.hasAcceptedConnection(tutor.getTutorId(), learner.getLearnerId())).thenReturn(false);

        assertStatus(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")),
                HttpStatus.FORBIDDEN);
        verify(spaces, never()).save(any());
    }

    @Test
    void rejectsDuplicateOpenClassroom() {
        allowConnection();
        when(spaces.existsByTutor_TutorIdAndLearner_LearnerIdAndStatusIn(eq(tutor.getTutorId()), eq(learner.getLearnerId()),
                argThat(st -> st.contains(LearningSpaceStatus.ACTIVE) && st.contains(LearningSpaceStatus.PENDING_CONFIRM)
                        && !st.contains(LearningSpaceStatus.PAUSED))))
                .thenReturn(true);

        assertStatus(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")),
                HttpStatus.CONFLICT);
        verify(spaces, never()).save(any());
    }

    // ----- Lịch học khi tạo lớp -----

    @Test
    void createRequiresValidStartDateAndTotalSessions() {
        allowConnection();
        UUID id = learner.getLearnerId();
        assertStatus(() -> service.create(asTutor(tutor), new ClassroomCreateRequest(id, "Lớp", SLOTS, null, 24)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(asTutor(tutor), new ClassroomCreateRequest(id, "Lớp", SLOTS, TODAY.minusDays(1), 24)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(asTutor(tutor), new ClassroomCreateRequest(id, "Lớp", SLOTS, TODAY.plusYears(2), 24)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(asTutor(tutor), new ClassroomCreateRequest(id, "Lớp", SLOTS, TODAY, null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(asTutor(tutor), new ClassroomCreateRequest(id, "Lớp", SLOTS, TODAY, 0)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(asTutor(tutor), new ClassroomCreateRequest(id, "Lớp", SLOTS, TODAY, 501)), HttpStatus.BAD_REQUEST);
        verify(spaces, never()).save(any());
    }

    @Test
    void createRejectsSlotOverlappingTutorsOtherClass() {
        allowConnection();
        LearningSpace other = space(tutor, learner(), LearningSpaceStatus.ACTIVE);
        when(schedules.findOpenSchedulesOfParticipants(eq(tutor.getTutorId()), eq(learner.getLearnerId()), any()))
                .thenReturn(List.of(com.kizuna.features.classroom.entity.ClassSchedule.builder()
                        .scheduleId(UUID.randomUUID()).space(other).dayOfWeek(1)
                        .startTime(LocalTime.of(20, 0)).endTime(LocalTime.of(21, 0)).build()));

        assertStatus(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")), HttpStatus.CONFLICT);
        verify(spaces, never()).save(any());
    }

    // ----- Đổi tên lớp -----

    @Test
    void tutorRenamesActiveClassroom() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        assertThat(service.rename(asTutor(tutor), s.getSpaceId(), "  Lớp N3  ").title()).isEqualTo("Lớp N3");
    }

    @Test
    void renameTellsLearnerOnlyWhenTitleActuallyChanges() {
        var notifier = mock(com.kizuna.features.classroom.service.ClassroomNotifier.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "notifier", notifier);
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        doReturn(s).when(spaces).save(s);   // giữ nguyên mã lớp giữa hai lần đổi tên (when(...) sẽ gọi mock cũ đổi mã)

        service.rename(asTutor(tutor), s.getSpaceId(), "Lớp N4");   // giữ nguyên tên
        verifyNoInteractions(notifier);

        service.rename(asTutor(tutor), s.getSpaceId(), "Lớp N3");
        verify(notifier).classRenamed(s, "Lớp N4", "Lớp N3");
    }

    @Test
    void renameRejectsBlankTitleLearnerAndReadOnlyClass() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        LearningSpace closed = space(tutor, learner, LearningSpaceStatus.COMPLETED);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        when(spaces.findWithParticipantsBySpaceId(closed.getSpaceId())).thenReturn(Optional.of(closed));

        assertStatus(() -> service.rename(asTutor(tutor), s.getSpaceId(), "  "), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.rename(asLearner(learner), s.getSpaceId(), "Lớp"), HttpStatus.FORBIDDEN);
        assertStatus(() -> service.rename(asTutor(tutor), closed.getSpaceId(), "Lớp"), HttpStatus.CONFLICT);
        assertThat(s.getTitle()).isEqualTo("Lớp N4");
    }

    // ----- Quyền truy cập lớp -----

    @Test
    void outsidersCannotAccessClassroom() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));

        assertStatus(() -> service.getDetail(asLearner(learner()), s.getSpaceId()), HttpStatus.FORBIDDEN);
        assertStatus(() -> service.getDetail(asTutor(tutor(TutorMembershipStatus.PREMIUM)), s.getSpaceId()), HttpStatus.FORBIDDEN);
        assertThat(service.getDetail(asLearner(learner), s.getSpaceId()).spaceId()).isEqualTo(s.getSpaceId());
    }

    @Test
    void missingClassroomIsNotFound() {
        when(spaces.findWithParticipantsBySpaceId(any())).thenReturn(Optional.empty());
        assertStatus(() -> service.getDetail(asTutor(tutor), UUID.randomUUID()), HttpStatus.NOT_FOUND);
    }

    @Test
    void onlyTutorOfActiveClassroomCanManage() {
        LearningSpace active = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        LearningSpace closed = space(tutor, learner, LearningSpaceStatus.COMPLETED);
        when(spaces.findWithParticipantsBySpaceId(active.getSpaceId())).thenReturn(Optional.of(active));
        when(spaces.findWithParticipantsBySpaceId(closed.getSpaceId())).thenReturn(Optional.of(closed));

        assertThat(service.loadManageableSpace(asTutor(tutor), active.getSpaceId())).isSameAs(active);
        assertStatus(() -> service.loadManageableSpace(asLearner(learner), active.getSpaceId()), HttpStatus.FORBIDDEN);
        assertStatus(() -> service.loadManageableSpace(asTutor(tutor), closed.getSpaceId()), HttpStatus.CONFLICT);
    }

    // ----- Học viên xác nhận lớp (PENDING_CONFIRM) -----

    @Test
    void createAllowsScheduleDifferentFromLearnerChosenSlotsAndTellsLearner() {
        allowConnection();
        // Học viên chọn Thứ Ba 18:00 khi kết nối; gia sư xếp Thứ Hai 19:00 → được tạo, học viên thấy chỗ khác khi xác nhận
        var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "notificationEvents", events);
        when(spaces.findAcceptedConnectionSlots(eq(tutor.getTutorId()), any()))
                .thenReturn(List.<Object[]>of(new Object[]{learner.getLearnerId(), 2, "18:00", "19:30"}));
        when(schedules.findBySpace_SpaceIdOrderByDayOfWeekAscStartTimeAsc(any())).thenAnswer(inv -> List.of(
                com.kizuna.features.classroom.entity.ClassSchedule.builder().dayOfWeek(1).startTime(LocalTime.of(19, 0)).endTime(LocalTime.of(20, 30)).build()));

        var r = service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp"));

        assertThat(r.status()).isEqualTo(LearningSpaceStatus.PENDING_CONFIRM);
        assertThat(r.connectionChanges()).containsExactly(new com.kizuna.features.classroom.dto.ConnectionChange("Lịch học",
                List.of("Thứ Ba 18:00–19:30"), List.of("Thứ Hai 19:00–20:30")));
        verify(events).publish(anyString(), eq("CONNECTION"), eq("Gia sư đã tạo lớp học, chờ bạn xác nhận"),
                argThat(c -> c.contains("lớp khác với yêu cầu kết nối của bạn")), anyString(), anyList());
    }

    @Test
    void classMatchingLearnerChoiceHasNoChanges() {
        allowConnection();
        when(spaces.findAcceptedConnectionSlots(eq(tutor.getTutorId()), any()))
                .thenReturn(List.<Object[]>of(new Object[]{learner.getLearnerId(), 1, "19:00"}));
        when(schedules.findBySpace_SpaceIdOrderByDayOfWeekAscStartTimeAsc(any())).thenAnswer(inv -> List.of(
                com.kizuna.features.classroom.entity.ClassSchedule.builder().dayOfWeek(1).startTime(LocalTime.of(19, 0)).endTime(LocalTime.of(20, 30)).build()));

        assertThat(service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")).connectionChanges()).isEmpty();
    }

    @Test
    void learnerConfirmsPendingClass() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        when(spaces.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.confirm(asLearner(learner), s.getSpaceId()).status()).isEqualTo(LearningSpaceStatus.ACTIVE);
    }

    @Test
    void learnerDeclinesPendingClassWithReason() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        when(spaces.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertStatus(() -> service.decline(asLearner(learner), s.getSpaceId(), "  ", "ADJUST"), HttpStatus.BAD_REQUEST);
        ClassroomSummaryResponse r = service.decline(asLearner(learner), s.getSpaceId(), "Muốn mỗi buổi 60 phút", "ADJUST");
        assertThat(r.status()).isEqualTo(LearningSpaceStatus.CLOSED);
        assertThat(r.statusNote()).isEqualTo("Muốn mỗi buổi 60 phút");
        verify(spaces, never()).cancelLatestAcceptedConnection(any(), any(), any()); // chỉ muốn đổi lịch: giữ kết nối
    }

    @Test
    void learnerDeclinesPendingClassAndEndsConnection() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        when(spaces.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.decline(asLearner(learner), s.getSpaceId(), "Không học nữa", "STOP").status())
                .isEqualTo(LearningSpaceStatus.CLOSED);
        verify(spaces).cancelLatestAcceptedConnection(tutor.getTutorId(), learner.getLearnerId(), "Không học nữa");
    }

    @Test
    void learnerReviewsTutorAfterCourseCompletedAndCanEditIt() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        UUID id = s.getSpaceId();
        when(spaces.findWithParticipantsBySpaceId(id)).thenReturn(Optional.of(s));

        assertStatus(() -> service.review(asLearner(learner), id, 5, null), HttpStatus.CONFLICT); // chưa học xong
        s.setStatus(LearningSpaceStatus.COMPLETED);
        assertStatus(() -> service.review(asLearner(learner), id, null, null), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.review(asLearner(learner), id, 6, null), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.review(asLearner(learner), id, 5, "a".repeat(1001)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.review(asTutor(tutor), id, 5, null), HttpStatus.FORBIDDEN);
        assertStatus(() -> service.review(asLearner(learner()), id, 5, null), HttpStatus.FORBIDDEN);
        verify(spaces, never()).upsertReview(any(), any(), any(), anyInt(), any());

        service.review(asLearner(learner), id, 4, "  Dạy dễ hiểu ");
        verify(spaces).upsertReview(learner.getLearnerId(), tutor.getTutorId(), id, 4, "Dạy dễ hiểu");
        // Đánh giá lại = sửa đánh giá cũ (DB giữ 1 dòng / học viên / gia sư), không báo lỗi
        service.review(asLearner(learner), id, 3, null);
        verify(spaces).upsertReview(learner.getLearnerId(), tutor.getTutorId(), id, 3, null);
        verify(spaces, times(2)).refreshTutorRating(tutor.getTutorId());
    }

    @Test
    void createExplainsWhenLearnerAlreadyHasPendingClass() {
        allowConnection();
        when(spaces.existsByTutor_TutorIdAndLearner_LearnerIdAndStatusIn(eq(tutor.getTutorId()), eq(learner.getLearnerId()), any()))
                .thenReturn(true);
        assertThatThrownBy(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")))
                .isInstanceOf(ClassroomException.class)
                .hasMessageContaining("lớp chờ xác nhận");
        verify(spaces, never()).save(any());
    }

    @Test
    void tutorWithdrawsPendingClass() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        when(spaces.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertStatus(() -> service.withdraw(asLearner(learner), s.getSpaceId()), HttpStatus.FORBIDDEN);
        ClassroomSummaryResponse r = service.withdraw(asTutor(tutor), s.getSpaceId());
        assertThat(r.status()).isEqualTo(LearningSpaceStatus.CLOSED);
        assertThat(r.statusNote()).contains("Gia sư đã hủy lớp");
        verify(spaces, atLeastOnce()).lockById(s.getSpaceId());
        // Lớp đã đóng thì không hủy lại được nữa
        assertStatus(() -> service.withdraw(asTutor(tutor), s.getSpaceId()), HttpStatus.CONFLICT);
    }

    @Test
    void pendingClassHoldsSlotsOnlyWithinConfirmWindow() {
        OffsetDateTime now = OffsetDateTime.now();
        LearningSpace pending = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        pending.setCreatedAt(now.minusHours(10));
        assertThat(ClassScheduleRules.holdsSlots(pending, now)).isTrue();   // còn 14 giờ để xác nhận
        pending.setCreatedAt(now.minusHours(25));
        assertThat(ClassScheduleRules.holdsSlots(pending, now)).isFalse();  // quá hạn: không chặn trùng lịch nữa
        LearningSpace active = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        active.setCreatedAt(now.minusDays(30));
        assertThat(ClassScheduleRules.holdsSlots(active, now)).isTrue();
    }

    @Test
    void onlyLearnerOfPendingClassCanConfirm() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        assertStatus(() -> service.confirm(asTutor(tutor), s.getSpaceId()), HttpStatus.FORBIDDEN);
        LearningSpace active = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findWithParticipantsBySpaceId(active.getSpaceId())).thenReturn(Optional.of(active));
        assertStatus(() -> service.confirm(asLearner(learner), active.getSpaceId()), HttpStatus.CONFLICT);
    }

    @Test
    void confirmAfter24HoursIsRejectedAndSchedulerClosesClass() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        s.setCreatedAt(OffsetDateTime.now().minusHours(25));
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        assertStatus(() -> service.confirm(asLearner(learner), s.getSpaceId()), HttpStatus.CONFLICT);

        when(spaces.findByStatusAndCreatedAtBefore(eq(LearningSpaceStatus.PENDING_CONFIRM), any())).thenReturn(List.of(s));
        assertThat(service.closeUnconfirmed()).isEqualTo(1);
        assertThat(s.getStatus()).isEqualTo(LearningSpaceStatus.CLOSED);
        assertThat(s.getStatusNote()).contains("24 giờ");
    }

    // ----- Hình thức học khi tạo lớp: điền sẵn theo kết nối, gia sư được đổi -----

    private static ClassroomCreateRequest reqMode(UUID learnerId, String mode, String location) {
        return new ClassroomCreateRequest(learnerId, "Lớp", SLOTS, TODAY, 24, mode, null, location);
    }

    private void learnerChose(String mode, String location) {
        when(spaces.findAcceptedConnectionDelivery(tutor.getTutorId(), learner.getLearnerId()))
                .thenReturn(List.<Object[]>of(new Object[]{mode, location}));
    }

    @Test
    void createAllowsModeDifferentFromLearnerChoiceAndListsIt() {
        allowConnection();
        learnerChose("ONLINE", null);

        var r = service.create(asTutor(tutor), reqMode(learner.getLearnerId(), "OFFLINE", "12 Lê Lợi"));

        assertThat(r.learningMode()).isEqualTo("OFFLINE");
        assertThat(r.connectionChanges()).containsExactly(new com.kizuna.features.classroom.dto.ConnectionChange("Hình thức học",
                List.of("Học online"), List.of("Học trực tiếp tại 12 Lê Lợi")));
    }

    @Test
    void onlineClassNeedsMeetingLink() {
        allowConnection();
        assertThatThrownBy(() -> service.create(asTutor(tutor), new ClassroomCreateRequest(learner.getLearnerId(), "Lớp", SLOTS, TODAY, 24, "ONLINE", " ", null)))
                .isInstanceOf(ClassroomException.class).hasMessageContaining("link phòng học");
        verify(spaces, never()).save(any());
    }

    @Test
    void createUsesLearnerChosenModeAndLocation() {
        allowConnection();
        learnerChose("OFFLINE", "Thanh Khê, Đà Nẵng");

        service.create(asTutor(tutor), reqMode(learner.getLearnerId(), null, null));
        verify(spaces).save(argThat(s -> "OFFLINE".equals(s.getLearningMode())
                && "Thanh Khê, Đà Nẵng".equals(s.getLocationDetails())));
    }

    @Test
    void createKeepsTutorEnteredAddressForChosenOfflineMode() {
        allowConnection();
        learnerChose("OFFLINE", "Thanh Khê");

        service.create(asTutor(tutor), reqMode(learner.getLearnerId(), "OFFLINE", "45 Hà Huy Tập, Thanh Khê"));
        verify(spaces).save(argThat(s -> "45 Hà Huy Tập, Thanh Khê".equals(s.getLocationDetails())));
    }

    @Test
    void legacyConnectionDefaultsToOnlineAndAllowsEither() {
        allowConnection();
        service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp"));
        verify(spaces).save(argThat(s -> "ONLINE".equals(s.getLearningMode())));
        service.create(asTutor(tutor), reqMode(learner.getLearnerId(), "OFFLINE", "Địa điểm A"));
        verify(spaces).save(argThat(s -> "OFFLINE".equals(s.getLearningMode())));
    }

    @Test
    void createRejectsUnknownMode() {
        allowConnection();
        assertStatus(() -> service.create(asTutor(tutor), reqMode(learner.getLearnerId(), "HYBRID", null)),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    void eligibleLearnersCarryAllowedModes() {
        Learner legacy = learner();
        when(spaces.findEligibleLearnerIds(tutor.getTutorId())).thenReturn(List.of(learner.getLearnerId(), legacy.getLearnerId()));
        when(learners.findAllById(any())).thenReturn(List.of(learner, legacy));
        when(spaces.findAcceptedConnectionDeliveries(eq(tutor.getTutorId()), any()))
                .thenReturn(List.<Object[]>of(new Object[]{learner.getLearnerId(), "OFFLINE", "Thanh Khê"}));

        List<EligibleLearnerResponse> result = service.listEligibleLearners(asTutor(tutor));
        var byId = result.stream().collect(java.util.stream.Collectors.toMap(EligibleLearnerResponse::learnerId, r -> r));
        // Không phụ thuộc bài đăng: luôn cả hai; hình thức học viên chọn chỉ để điền sẵn
        assertThat(byId.get(learner.getLearnerId()).allowedModes()).containsExactly("ONLINE", "OFFLINE");
        assertThat(byId.get(learner.getLearnerId()).learningMode()).isEqualTo("OFFLINE");
        assertThat(byId.get(legacy.getLearnerId()).allowedModes()).containsExactly("ONLINE", "OFFLINE");
    }

    // ----- Quá hạn xác nhận: đóng ngay khi mở trang, báo cả hai bên -----

    private LearningSpace expiredPending() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        s.setCreatedAt(OffsetDateTime.now().minusHours(25));
        return s;
    }

    @Test
    void learnerListClosesExpiredPendingClassAndNotifiesBoth() {
        LearningSpace s = expiredPending();
        LearningSpace fresh = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        when(spaces.findByLearner_LearnerIdOrderByCreatedAtDesc(learner.getLearnerId())).thenReturn(List.of(s, fresh));
        var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "notificationEvents", events);

        List<ClassroomSummaryResponse> result = service.listMine(asLearner(learner));

        assertThat(s.getStatus()).isEqualTo(LearningSpaceStatus.CLOSED);
        assertThat(s.getStatusNote()).isEqualTo(ClassroomServiceImpl.UNCONFIRMED_NOTE);
        assertThat(fresh.getStatus()).isEqualTo(LearningSpaceStatus.PENDING_CONFIRM);
        assertThat(result).filteredOn(r -> r.spaceId().equals(s.getSpaceId()))
                .extracting(ClassroomSummaryResponse::status).containsExactly(LearningSpaceStatus.CLOSED);
        verify(events).publish(eq("classroom:" + s.getSpaceId() + ":expired"), eq("CONNECTION"), anyString(), anyString(),
                eq("/tutor/classrooms"), eq(List.of(tutor.getUser().getUserId())));
        verify(events).publish(eq("classroom:" + s.getSpaceId() + ":expired-learner"), eq("CONNECTION"),
                eq("Lớp học đã quá hạn xác nhận"), contains("liên hệ gia sư"), eq("/pages/my-courses/"),
                eq(List.of(learner.getUser().getUserId())));
    }

    @Test
    void detailClosesExpiredPendingClass() {
        LearningSpace s = expiredPending();
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));

        assertThat(service.getDetail(asTutor(tutor), s.getSpaceId()).status()).isEqualTo(LearningSpaceStatus.CLOSED);
    }

    @Test
    void schedulerNotifiesLearnerToo() {
        LearningSpace s = expiredPending();
        when(spaces.findByStatusAndCreatedAtBefore(eq(LearningSpaceStatus.PENDING_CONFIRM), any())).thenReturn(List.of(s));
        var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "notificationEvents", events);

        assertThat(service.closeUnconfirmed()).isEqualTo(1);
        verify(events).publish(eq("classroom:" + s.getSpaceId() + ":expired-learner"), any(), any(), any(), any(),
                eq(List.of(learner.getUser().getUserId())));
    }

    @Test
    void eligibleLearnerCarriesLastUnconfirmedClose() {
        LearningSpace s = expiredPending();
        when(spaces.findByTutor_TutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(List.of(s));
        when(spaces.findEligibleLearnerIds(tutor.getTutorId())).thenReturn(List.of(learner.getLearnerId()));
        when(learners.findAllById(any())).thenReturn(List.of(learner));

        List<EligibleLearnerResponse> result = service.listEligibleLearners(asTutor(tutor));

        assertThat(s.getStatus()).isEqualTo(LearningSpaceStatus.CLOSED);
        assertThat(result.get(0).lastUnconfirmedAt()).isNotNull();
    }

    // ----- Từ chối kiểu "không muốn học nữa" -----

    private LearningSpace pendingOf() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        when(spaces.save(any())).thenAnswer(inv -> inv.getArgument(0));
        return s;
    }

    @Test
    void declineStopNeedsNoReasonAndTellsTutor() {
        LearningSpace s = pendingOf();
        var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "notificationEvents", events);

        ClassroomSummaryResponse r = service.decline(asLearner(learner), s.getSpaceId(), "  ", "STOP");

        assertThat(r.status()).isEqualTo(LearningSpaceStatus.CLOSED);
        assertThat(s.getStatusNote()).isEqualTo(ClassroomServiceImpl.STOPPED_NOTE);
        verify(events).publish(eq("classroom:" + s.getSpaceId() + ":declined"), eq("CONNECTION"),
                eq("Học viên không muốn tiếp tục học"), contains("yêu cầu kết nối mới"), any(), any());
    }

    @Test
    void declineStopKeepsOptionalReason() {
        LearningSpace s = pendingOf();
        service.decline(asLearner(learner), s.getSpaceId(), "Em đã tìm được lớp khác", "stop");
        assertThat(s.getStatusNote()).isEqualTo(ClassroomServiceImpl.STOPPED_NOTE + ". Lý do: Em đã tìm được lớp khác");
    }

    @Test
    void declineAdjustStillNeedsReasonAndUnknownTypeRejected() {
        LearningSpace s = pendingOf();
        assertStatus(() -> service.decline(asLearner(learner), s.getSpaceId(), " ", "ADJUST"), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.decline(asLearner(learner), s.getSpaceId(), "abc", "MAYBE"), HttpStatus.BAD_REQUEST);
        assertThat(s.getStatus()).isEqualTo(LearningSpaceStatus.PENDING_CONFIRM);
    }

    private LearningSpace stoppedClass(OffsetDateTime at) {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.CLOSED);
        s.setStatusNote(ClassroomServiceImpl.STOPPED_NOTE);
        s.setCreatedAt(at.minusHours(2));
        s.setUpdatedAt(at);
        when(spaces.findByTutor_TutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(List.of(s));
        return s;
    }

    @Test
    void stoppedLearnerLeavesEligibleListUntilNewConnectionAccepted() {
        OffsetDateTime stoppedAt = OffsetDateTime.now().minusDays(1);
        stoppedClass(stoppedAt);
        when(spaces.findEligibleLearnerIds(tutor.getTutorId())).thenReturn(List.of(learner.getLearnerId()));
        when(learners.findAllById(any())).thenReturn(List.of(learner));
        // Kết nối cũ (trước lúc từ chối) → vẫn bị loại
        when(spaces.findLatestAcceptedAt(eq(tutor.getTutorId()), any()))
                .thenReturn(List.<Object[]>of(new Object[]{learner.getLearnerId(), stoppedAt.minusDays(3).toInstant()}));
        assertThat(service.listEligibleLearners(asTutor(tutor))).isEmpty();

        // Học viên gửi yêu cầu kết nối mới, gia sư chấp nhận sau lúc từ chối → hiện lại
        when(spaces.findLatestAcceptedAt(eq(tutor.getTutorId()), any()))
                .thenReturn(List.<Object[]>of(new Object[]{learner.getLearnerId(), OffsetDateTime.now()}));
        assertThat(service.listEligibleLearners(asTutor(tutor))).extracting(EligibleLearnerResponse::learnerId)
                .containsExactly(learner.getLearnerId());
    }

    @Test
    void createRejectedForStoppedLearner() {
        allowConnection();
        stoppedClass(OffsetDateTime.now().minusHours(1));

        assertThatThrownBy(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")))
                .isInstanceOf(ClassroomException.class).hasMessageContaining("không muốn tiếp tục học");
        verify(spaces, never()).save(any());
    }

    @Test
    void adjustDeclineDoesNotBlockRecreate() {
        allowConnection();
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.CLOSED);
        s.setStatusNote("Muốn mỗi buổi 60 phút");
        when(spaces.findByTutor_TutorIdOrderByCreatedAtDesc(tutor.getTutorId())).thenReturn(List.of(s));

        assertThat(service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")).status())
                .isEqualTo(LearningSpaceStatus.PENDING_CONFIRM);
    }

    // ----- Ca của kết nối đã đồng ý, đang chờ tạo lớp (của người khác) cũng giữ giờ -----

    @Test
    void createRejectedWhenSlotHeldByTutorsOtherAcceptedConnection() {
        allowConnection();
        // SLOTS = Thứ Hai 19:00–20:30; gia sư đã nhận kết nối của học viên khác Thứ Hai 20:00–21:00, chưa tạo lớp
        when(schedules.findHeldConnectionSlots(eq(tutor.getTutorId()), eq(learner.getLearnerId()), any()))
                .thenReturn(List.<Object[]>of(new Object[]{tutor.getTutorId(), 1, "20:00", "21:00"}));

        assertThatThrownBy(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")))
                .isInstanceOf(ClassroomException.class)
                .hasMessageContaining("trùng với ca bạn đã nhận kết nối của học viên khác (Thứ Hai 20:00–21:00)");
        verify(spaces, never()).save(any());
    }

    @Test
    void createRejectedWhenLearnerHeldByAnotherTutorWithoutRevealingName() {
        allowConnection();
        when(schedules.findHeldConnectionSlots(eq(tutor.getTutorId()), eq(learner.getLearnerId()), any()))
                .thenReturn(List.<Object[]>of(new Object[]{UUID.randomUUID(), 1, "18:30", null}));

        assertThatThrownBy(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")))
                .isInstanceOf(ClassroomException.class)
                .hasMessageContaining("trùng với ca học viên đã được gia sư khác nhận kết nối (Thứ Hai 18:30–19:30)");
    }

    @Test
    void heldConnectionOnOtherTimeDoesNotBlockAndOnlyLast24HoursCount() {
        allowConnection();
        when(schedules.findHeldConnectionSlots(any(), any(), any()))
                .thenReturn(List.<Object[]>of(new Object[]{tutor.getTutorId(), 1, "20:30", "21:30"}));

        assertThat(service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")).status())
                .isEqualTo(LearningSpaceStatus.PENDING_CONFIRM);
        // Kết nối đồng ý quá 24 giờ mà chưa tạo lớp (quá hạn) không còn giữ ca: truy vấn chỉ lấy kết nối đồng ý sau mốc này
        var since = org.mockito.ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(schedules).findHeldConnectionSlots(eq(tutor.getTutorId()), eq(learner.getLearnerId()), since.capture());
        assertThat(since.getValue()).isBetween(OffsetDateTime.now().minusHours(24).minusMinutes(1), OffsetDateTime.now().minusHours(24).plusMinutes(1));
    }
}
