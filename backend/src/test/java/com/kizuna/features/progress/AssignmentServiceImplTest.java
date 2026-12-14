package com.kizuna.features.progress;

import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.dto.AssignmentDetailResponse;
import com.kizuna.features.progress.dto.AssignmentRequest;
import com.kizuna.features.progress.dto.AssignmentSummaryResponse;
import com.kizuna.features.progress.dto.SubmissionState;
import com.kizuna.features.progress.entity.Assignment;
import com.kizuna.features.progress.repository.AssignmentRepository;
import com.kizuna.features.progress.repository.AssignmentSubmissionRepository;
import com.kizuna.features.progress.service.impl.AssignmentServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kizuna.features.progress.ProgressTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AssignmentServiceImplTest {

    private ClassroomService classrooms;
    private AssignmentRepository assignments;
    private AssignmentSubmissionRepository submissions;
    private com.kizuna.features.progress.repository.AssignmentFileRepository assignmentFiles;
    private com.kizuna.features.progress.repository.SubmissionFileRepository submissionFiles;
    private com.kizuna.features.progress.service.AssignmentAttachmentService attachments;
    private AssignmentServiceImpl service;

    private Tutor tutor;
    private Learner learner;
    private LearningSpace space;
    private CurrentActor tutorActor;
    private CurrentActor learnerActor;

    @BeforeEach
    void setUp() {
        classrooms = mock(ClassroomService.class);
        assignments = mock(AssignmentRepository.class);
        submissions = mock(AssignmentSubmissionRepository.class);
        assignmentFiles = mock(com.kizuna.features.progress.repository.AssignmentFileRepository.class);
        submissionFiles = mock(com.kizuna.features.progress.repository.SubmissionFileRepository.class);
        attachments = mock(com.kizuna.features.progress.service.AssignmentAttachmentService.class);
        service = new AssignmentServiceImpl(classrooms, assignments, submissions, assignmentFiles, submissionFiles,
                attachments, CLOCK);

        tutor = tutor();
        learner = learner();
        space = space(tutor, learner);
        tutorActor = asTutor(tutor);
        learnerActor = asLearner(learner);

        when(classrooms.loadAccessibleSpace(any(), eq(space.getSpaceId()))).thenReturn(space);
        when(classrooms.loadManageableSpace(tutorActor, space.getSpaceId())).thenReturn(space);
        when(assignments.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment a = inv.getArgument(0);
            if (a.getAssignmentId() == null) a.setAssignmentId(UUID.randomUUID());
            return a;
        });
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOf(ClassroomException.class)
                .extracting(e -> ((ClassroomException) e).getStatus()).isEqualTo(status);
    }

    private Assignment stored(java.time.OffsetDateTime due) {
        Assignment a = assignment(space, due);
        when(assignments.findByAssignmentIdAndSpace_SpaceId(a.getAssignmentId(), space.getSpaceId()))
                .thenReturn(Optional.of(a));
        return a;
    }

    // ----- UC-66 Create -----

    @Test
    void createsAssignmentWithDefaults() {
        AssignmentSummaryResponse r = service.create(tutorActor, space.getSpaceId(),
                new AssignmentRequest("  Ngữ pháp buổi 5 ", "  Viết 10 câu ", NOW.plusDays(2), null));

        assertThat(r.title()).isEqualTo("Ngữ pháp buổi 5");
        assertThat(r.description()).isEqualTo("Viết 10 câu");
        assertThat(r.totalPoints()).isEqualByComparingTo("100");
        assertThat(r.canEdit()).isTrue();
        verify(assignments).save(argThat(a -> a.getSpace() == space));
    }

    @Test
    void createWithoutDeadlineAllowed() {
        assertThat(service.create(tutorActor, space.getSpaceId(), new AssignmentRequest("Bài", null, null, null))
                .dueDate()).isNull();
    }

    @Test
    void createRejectsInvalidInput() {
        UUID id = space.getSpaceId();
        assertStatus(() -> service.create(tutorActor, id, new AssignmentRequest(" ", null, null, null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(tutorActor, id, new AssignmentRequest("a".repeat(151), null, null, null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(tutorActor, id, new AssignmentRequest("Bài", "a".repeat(5001), null, null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(tutorActor, id, new AssignmentRequest("Bài", null, NOW.minusMinutes(1), null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(tutorActor, id, new AssignmentRequest("Bài", null, null, new BigDecimal("0"))), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(tutorActor, id, new AssignmentRequest("Bài", null, null, new BigDecimal("1000"))), HttpStatus.BAD_REQUEST);
        verify(assignments, never()).save(any());
    }

    // ----- UC-63 View -----

    @Test
    void listShowsLatestStateForLearner() {
        Assignment a = assignment(space, NOW.minusDays(1));
        when(assignments.findBySpace_SpaceIdOrderByCreatedAtDesc(space.getSpaceId())).thenReturn(List.of(a));
        when(submissions.findByAssignment_AssignmentIdInAndLearner_LearnerIdOrderByAttemptNumberAsc(List.of(a.getAssignmentId()), learner.getLearnerId()))
                .thenReturn(List.of(submission(a, learner, 1, NOW.minusDays(2), false)));

        AssignmentSummaryResponse r = service.list(learnerActor, space.getSpaceId()).get(0);

        assertThat(r.submissionState()).isEqualTo(SubmissionState.ON_TIME);
        assertThat(r.canSubmit()).isFalse();          // đã nộp
        assertThat(r.canEditSubmission()).isTrue();   // quá hạn nhưng cho nộp muộn (mặc định) → vẫn sửa được tới khi chấm
        assertThat(r.allowLate()).isTrue();
        assertThat(r.canGrade()).isFalse();           // học viên không chấm
        assertThat(r.canEdit()).isFalse();
    }

    @Test
    void overdueIsLockedForLearnerWhenTutorDisallowsLateWork() {
        Assignment submitted = assignment(space, NOW.minusDays(1));
        submitted.setAllowLate(false);
        Assignment missing = assignment(space, NOW.minusDays(1));
        missing.setAllowLate(false);
        when(assignments.findBySpace_SpaceIdOrderByCreatedAtDesc(space.getSpaceId())).thenReturn(List.of(submitted, missing));
        // Một truy vấn cho cả lớp: bài "missing" không có dòng nào
        when(submissions.findByAssignment_AssignmentIdInAndLearner_LearnerIdOrderByAttemptNumberAsc(
                List.of(submitted.getAssignmentId(), missing.getAssignmentId()), learner.getLearnerId()))
                .thenReturn(List.of(submission(submitted, learner, 1, NOW.minusDays(2), false)));

        List<AssignmentSummaryResponse> list = service.list(learnerActor, space.getSpaceId());
        AssignmentSummaryResponse done = list.stream().filter(x -> x.assignmentId().equals(submitted.getAssignmentId())).findFirst().orElseThrow();
        AssignmentSummaryResponse todo = list.stream().filter(x -> x.assignmentId().equals(missing.getAssignmentId())).findFirst().orElseThrow();
        assertThat(done.allowLate()).isFalse();
        assertThat(done.canEditSubmission()).isFalse();             // quá hạn, không nhận nộp muộn → khóa
        assertThat(todo.submissionState()).isEqualTo(SubmissionState.OVERDUE_NOT_SUBMITTED); // "Còn thiếu"
        assertThat(todo.canSubmit()).isFalse();
    }

    @Test
    void listForTutorAllowsGradingAfterDeadline() {
        Assignment a = assignment(space, NOW.minusDays(1));
        when(assignments.findBySpace_SpaceIdOrderByCreatedAtDesc(space.getSpaceId())).thenReturn(List.of(a));
        when(submissions.findByAssignment_AssignmentIdInAndLearner_LearnerIdOrderByAttemptNumberAsc(any(), any()))
                .thenReturn(List.of(submission(a, learner, 1, NOW.minusHours(1), false)));

        AssignmentSummaryResponse r = service.list(tutorActor, space.getSpaceId()).get(0);

        assertThat(r.submissionState()).isEqualTo(SubmissionState.LATE);
        assertThat(r.canGrade()).isTrue();
        assertThat(r.canSubmit()).isFalse();
    }

    @Test
    void listLoadsSubmissionsOfAllAssignmentsInOneQuery() {
        Assignment first = assignment(space, NOW.plusDays(1));
        Assignment second = assignment(space, NOW.plusDays(2));
        when(assignments.findBySpace_SpaceIdOrderByCreatedAtDesc(space.getSpaceId())).thenReturn(List.of(first, second));
        when(submissions.findByAssignment_AssignmentIdInAndLearner_LearnerIdOrderByAttemptNumberAsc(any(), any()))
                .thenReturn(List.of(submission(second, learner, 1, NOW.minusHours(1), false)));

        List<AssignmentSummaryResponse> list = service.list(tutorActor, space.getSpaceId());

        assertThat(list).extracting(AssignmentSummaryResponse::submissionState)
                .containsExactly(SubmissionState.NOT_SUBMITTED, SubmissionState.ON_TIME);
        verify(submissions).findByAssignment_AssignmentIdInAndLearner_LearnerIdOrderByAttemptNumberAsc(
                List.of(first.getAssignmentId(), second.getAssignmentId()), learner.getLearnerId());
        verify(submissions, never()).findByAssignment_AssignmentIdAndLearner_LearnerIdOrderByAttemptNumberAsc(any(), any());
    }

    @Test
    void listForSpacesLoadsEveryClassAtOnceAndKeepsEachClassLearnersWorkOnly() {
        Learner other = learner();
        LearningSpace otherSpace = space(tutor, other);
        Assignment mine = assignment(space, NOW.plusDays(1));
        Assignment theirs = assignment(otherSpace, NOW.plusDays(1));
        when(assignments.findBySpace_SpaceIdInOrderByCreatedAtDesc(any())).thenReturn(List.of(mine, theirs));
        // Bài nộp của "other" cho bài của lớp "space" (dữ liệu lạ) không được tính cho lớp "space"
        when(submissions.findByAssignment_AssignmentIdInOrderByAttemptNumberAsc(any())).thenReturn(List.of(
                submission(mine, other, 1, NOW.minusHours(1), false),
                submission(theirs, other, 1, NOW.minusHours(1), false)));

        var result = service.listForSpaces(tutorActor, List.of(space, otherSpace));

        assertThat(result.get(space.getSpaceId())).singleElement()
                .extracting(AssignmentSummaryResponse::submissionState).isEqualTo(SubmissionState.NOT_SUBMITTED);
        assertThat(result.get(otherSpace.getSpaceId())).singleElement()
                .extracting(AssignmentSummaryResponse::submissionState).isEqualTo(SubmissionState.ON_TIME);
        // Một truy vấn cho mọi lớp, không truy vấn theo từng lớp / từng bài
        verify(assignments, never()).findBySpace_SpaceIdOrderByCreatedAtDesc(any());
        verify(submissions, never()).findByAssignment_AssignmentIdAndLearner_LearnerIdOrderByAttemptNumberAsc(any(), any());
    }

    @Test
    void listDeniedForOutsiders() {
        CurrentActor outsider = asLearner(learner());
        when(classrooms.loadAccessibleSpace(outsider, space.getSpaceId())).thenThrow(ClassroomException.forbidden("x"));
        assertStatus(() -> service.list(outsider, space.getSpaceId()), HttpStatus.FORBIDDEN);
        verify(assignments, never()).findBySpace_SpaceIdOrderByCreatedAtDesc(any());
    }

    @Test
    void detailReturnsSubmissionsOfClassroomLearnerOnly() {
        Assignment a = stored(NOW.plusDays(1));
        when(submissions.findByAssignment_AssignmentIdAndLearner_LearnerIdOrderByAttemptNumberAsc(a.getAssignmentId(), learner.getLearnerId()))
                .thenReturn(List.of(submission(a, learner, 1, NOW.minusHours(2), false),
                        submission(a, learner, 2, NOW.minusHours(1), false)));

        AssignmentDetailResponse d = service.detail(learnerActor, space.getSpaceId(), a.getAssignmentId());

        // Mỗi học viên một bài nộp: chỉ trả bài nộp hiện tại (dòng mới nhất của dữ liệu cũ)
        assertThat(d.submissions()).extracting(s -> s.attemptNumber()).containsExactly(2);
        assertThat(d.assignment().canSubmit()).isFalse();
        assertThat(d.assignment().canEditSubmission()).isTrue();
        verify(submissions).findByAssignment_AssignmentIdAndLearner_LearnerIdOrderByAttemptNumberAsc(a.getAssignmentId(), learner.getLearnerId());
    }

    @Test
    void detailNotFoundForAssignmentOfOtherClassroom() {
        when(assignments.findByAssignmentIdAndSpace_SpaceId(any(), eq(space.getSpaceId()))).thenReturn(Optional.empty());
        assertStatus(() -> service.detail(tutorActor, space.getSpaceId(), UUID.randomUUID()), HttpStatus.NOT_FOUND);
    }

    // ----- Không quá ngày kết thúc khóa -----

    @Test
    void opensAndDueMustNotBeAfterTheCourseEndDate() {
        java.time.LocalDate end = NOW.toLocalDate().plusDays(5);
        when(classrooms.courseEndDate(space)).thenReturn(end);
        java.time.OffsetDateTime lastMinute = end.atTime(23, 59).atOffset(NOW.getOffset());

        assertThatThrownBy(() -> service.create(tutorActor, space.getSpaceId(),
                new AssignmentRequest("Bài", "x", lastMinute.plusMinutes(1), null)))
                .isInstanceOfSatisfying(ClassroomException.class, e -> assertThat(e.getFieldErrors().get("dueDate"))
                        .contains("không được sau ngày kết thúc khóa học"));
        assertThatThrownBy(() -> service.create(tutorActor, space.getSpaceId(),
                new AssignmentRequest("Bài", "x", null, null, lastMinute.plusDays(1))))
                .isInstanceOfSatisfying(ClassroomException.class, e -> assertThat(e.getFieldErrors()).containsKey("opensAt"));
        assertThat(service.create(tutorActor, space.getSpaceId(), new AssignmentRequest("Bài", "x", lastMinute, null)))
                .isNotNull();
    }

    @Test
    void assignmentWhoseDueIsAlreadyPastANewlyShortenedCourseEndCanStillBeEdited() {
        when(classrooms.courseEndDate(space)).thenReturn(NOW.toLocalDate().plusDays(1));
        Assignment a = stored(NOW.plusDays(4));   // hạn đặt trước khi khóa bị kéo kết thúc sớm
        service.update(tutorActor, space.getSpaceId(), a.getAssignmentId(), new AssignmentRequest("Đổi tên", "x", NOW.plusDays(4), null));
        assertThat(a.getTitle()).isEqualTo("Đổi tên");
        assertStatus(() -> service.update(tutorActor, space.getSpaceId(), a.getAssignmentId(),
                new AssignmentRequest("Đổi tên", "x", NOW.plusDays(5), null)), HttpStatus.BAD_REQUEST);
    }

    // ----- UC-95 Update -----

    @Test
    void updateRejectsNewPastDeadline() {
        Assignment a = stored(NOW.plusDays(1));
        assertStatus(() -> service.update(tutorActor, space.getSpaceId(), a.getAssignmentId(),
                new AssignmentRequest("Bài", null, NOW.minusHours(1), null)), HttpStatus.BAD_REQUEST);
        assertThat(a.getDueDate()).isEqualTo(NOW.plusDays(1));
    }

    @Test
    void updateBlockedAfterGrading() {
        Assignment a = stored(NOW.minusDays(1));
        when(submissions.existsByAssignment_AssignmentIdAndFinalizedTrue(a.getAssignmentId())).thenReturn(true);
        assertStatus(() -> service.update(tutorActor, space.getSpaceId(), a.getAssignmentId(),
                new AssignmentRequest("Bài", null, null, null)), HttpStatus.CONFLICT);
        verify(assignments, never()).save(any());
    }

    // ----- FE-12: thông báo khi sửa bài tập -----

    @Test
    void updateNotifiesLearnerOnlyWhenSomethingChanged() {
        var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "notificationEvents", events);
        Assignment a = stored(NOW.plusDays(2));

        service.update(tutorActor, space.getSpaceId(), a.getAssignmentId(),
                new AssignmentRequest(a.getTitle(), a.getDescription(), a.getDueDate(), a.getTotalPoints()));
        verifyNoInteractions(events);

        service.update(tutorActor, space.getSpaceId(), a.getAssignmentId(),
                new AssignmentRequest(a.getTitle(), a.getDescription(), NOW.plusDays(5), a.getTotalPoints()));
        verify(events).publish(org.mockito.ArgumentMatchers.startsWith("assignment:" + a.getAssignmentId() + ":updated:"),
                org.mockito.ArgumentMatchers.eq("ASSIGNMENT"), org.mockito.ArgumentMatchers.eq("Bài tập được cập nhật"),
                org.mockito.ArgumentMatchers.contains("hạn nộp đổi thành"), org.mockito.ArgumentMatchers.eq("/learner/my-courses"),
                org.mockito.ArgumentMatchers.eq(List.of(learner.getUser().getUserId())));
    }


    // ----- Thông báo theo giờ mở bài -----

    private com.kizuna.features.notification.service.NotificationEvents events() {
        var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "notificationEvents", events);
        return events;
    }

    private void verifyPublished(com.kizuna.features.notification.service.NotificationEvents events, UUID assignmentId) {
        verify(events).publish(eq("assignment:" + assignmentId + ":published"), eq("ASSIGNMENT"), eq("Có bài tập mới"),
                any(), eq("/learner/my-courses"), eq(List.of(learner.getUser().getUserId())));
    }

    @Test
    void createNotifiesLearnerNowOnlyWhenAssignmentIsAlreadyOpen() {
        var events = events();
        AssignmentSummaryResponse open = service.create(tutorActor, space.getSpaceId(),
                new AssignmentRequest("Bài mở ngay", null, NOW.plusDays(3), null));
        verifyPublished(events, open.assignmentId());

        var later = events();
        service.create(tutorActor, space.getSpaceId(),
                new AssignmentRequest("Bài hẹn giờ", null, NOW.plusDays(5), null, NOW.plusDays(2)));
        verifyNoInteractions(later);   // chưa tới giờ mở: học viên chưa thấy bài nên chưa báo
    }

    @Test
    void updateOfNotYetOpenAssignmentDoesNotNotifyButOpeningItEarlyAnnouncesIt() {
        var events = events();
        Assignment a = stored(NOW.plusDays(5));
        a.setOpensAt(NOW.plusDays(2));

        service.update(tutorActor, space.getSpaceId(), a.getAssignmentId(),
                new AssignmentRequest(a.getTitle(), a.getDescription(), NOW.plusDays(6), a.getTotalPoints(), NOW.plusDays(2)));
        verifyNoInteractions(events);   // vẫn chưa mở: không báo "Bài tập được cập nhật"

        service.update(tutorActor, space.getSpaceId(), a.getAssignmentId(),
                new AssignmentRequest(a.getTitle(), a.getDescription(), NOW.plusDays(6), a.getTotalPoints(), null));
        verifyPublished(events, a.getAssignmentId());   // gia sư bỏ hẹn giờ → mở ngay → báo bài mới, không báo "cập nhật"
        verify(events, never()).publish(org.mockito.ArgumentMatchers.contains(":updated:"), any(), any(), any(), any(), any());
    }

    @Test
    void notifyOpenedAnnouncesEachAssignmentThatReachedItsOpenTime() {
        var events = events();
        Assignment a = assignment(space, NOW.plusDays(3));
        a.setOpensAt(NOW.minusMinutes(1));
        when(assignments.findOpenedWithoutNotice(NOW, NOW.minusDays(7))).thenReturn(List.of(a));

        assertThat(service.notifyOpened()).isEqualTo(1);
        verifyPublished(events, a.getAssignmentId());
    }

    // ----- Xóa bài tập -----

    @Test
    void deleteRemovesAssignmentWithoutSubmissionsAndTellsLearnerIfTheySawIt() {
        var events = events();
        Assignment a = stored(NOW.plusDays(2));

        service.delete(tutorActor, space.getSpaceId(), a.getAssignmentId());

        verify(attachments).deleteAllOf(a.getAssignmentId());
        verify(assignments).delete(a);
        verify(events).publish(eq("assignment:" + a.getAssignmentId() + ":deleted"), eq("ASSIGNMENT"), eq("Bài tập đã bị gỡ"),
                any(), eq("/learner/my-courses"), eq(List.of(learner.getUser().getUserId())));
    }

    @Test
    void deleteOfNotYetOpenAssignmentDoesNotNotify() {
        var events = events();
        Assignment a = stored(NOW.plusDays(5));
        a.setOpensAt(NOW.plusDays(1));

        service.delete(tutorActor, space.getSpaceId(), a.getAssignmentId());

        verify(assignments).delete(a);
        verifyNoInteractions(events);
    }

    @Test
    void deleteIsBlockedOnceLearnerSubmitted() {
        Assignment a = stored(NOW.plusDays(2));
        when(submissions.existsByAssignment_AssignmentId(a.getAssignmentId())).thenReturn(true);

        assertStatus(() -> service.delete(tutorActor, space.getSpaceId(), a.getAssignmentId()), HttpStatus.CONFLICT);
        verify(assignments, never()).delete(any());
        verify(attachments, never()).deleteAllOf(any());
    }

    @Test
    void learnerCannotDeleteAssignment() {
        Assignment a = stored(NOW.plusDays(2));
        assertThatThrownBy(() -> service.delete(learnerActor, space.getSpaceId(), a.getAssignmentId()))
                .isInstanceOf(ClassroomException.class);
        verify(assignments, never()).delete(any());
    }
}
