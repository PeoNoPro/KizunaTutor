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

    private static ClassroomCreateRequest req(UUID learnerId, String title) {
        return new ClassroomCreateRequest(learnerId, title, SLOTS, TODAY, 24);
    }

    private static ClassroomCreateRequest reqWith(UUID learnerId, List<ClassScheduleRequest> slots) {
        return new ClassroomCreateRequest(learnerId, "Lớp", slots, TODAY, 24);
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
                argThat(st -> st.contains(LearningSpaceStatus.ACTIVE) && st.contains(LearningSpaceStatus.PAUSED))))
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
    void createRejectsScheduleDifferentFromLearnerChosenSlots() {
        allowConnection();
        // Học viên chọn Thứ Ba 18:00 khi kết nối (truy vấn trả thứ theo quy ước lớp học); gia sư xếp Thứ Hai 19:00 → không được
        when(spaces.findAcceptedConnectionSlots(eq(tutor.getTutorId()), any()))
                .thenReturn(List.<Object[]>of(new Object[]{learner.getLearnerId(), 2, "18:00"}));
        assertStatus(() -> service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")), HttpStatus.BAD_REQUEST);
        verify(spaces, never()).save(any());
    }

    @Test
    void createAcceptsScheduleMatchingLearnerChosenSlots() {
        allowConnection();
        when(spaces.findAcceptedConnectionSlots(eq(tutor.getTutorId()), any()))
                .thenReturn(List.<Object[]>of(new Object[]{learner.getLearnerId(), 1, "19:00"}));
        assertThat(service.create(asTutor(tutor), req(learner.getLearnerId(), "Lớp")).status())
                .isEqualTo(LearningSpaceStatus.PENDING_CONFIRM);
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

        assertStatus(() -> service.decline(asLearner(learner), s.getSpaceId(), "  ", true), HttpStatus.BAD_REQUEST);
        ClassroomSummaryResponse r = service.decline(asLearner(learner), s.getSpaceId(), "Muốn mỗi buổi 60 phút", false);
        assertThat(r.status()).isEqualTo(LearningSpaceStatus.CLOSED);
        assertThat(r.statusNote()).isEqualTo("Muốn mỗi buổi 60 phút");
        verify(spaces, never()).cancelLatestAcceptedConnection(any(), any(), any()); // chỉ muốn đổi lịch: giữ kết nối
    }

    @Test
    void learnerDeclinesPendingClassAndEndsConnection() {
        LearningSpace s = space(tutor, learner, LearningSpaceStatus.PENDING_CONFIRM);
        when(spaces.findWithParticipantsBySpaceId(s.getSpaceId())).thenReturn(Optional.of(s));
        when(spaces.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.decline(asLearner(learner), s.getSpaceId(), "Không học nữa", true).status())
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
}
