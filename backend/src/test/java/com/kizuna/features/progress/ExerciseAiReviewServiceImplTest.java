package com.kizuna.features.progress;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.payment.service.AiQuotaService;
import com.kizuna.features.progress.dto.ExerciseAiReviewResponse;
import com.kizuna.features.progress.repository.ExerciseAiReviewRepository;
import com.kizuna.features.progress.repository.ExerciseAiReviewRepository.AttemptRef;
import com.kizuna.features.progress.repository.ExerciseAiReviewRepository.Candidate;
import com.kizuna.features.progress.repository.ExerciseAiReviewRepository.NotifyTarget;
import com.kizuna.features.progress.repository.ExerciseAiReviewRepository.ReviewRow;
import com.kizuna.features.progress.service.impl.ExerciseAiClient;
import com.kizuna.features.progress.service.impl.ExerciseAiReviewServiceImpl;
import com.kizuna.features.progress.util.ExerciseQuestionEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kizuna.features.progress.service.impl.ExerciseAiReviewServiceImpl.DONE;
import static com.kizuna.features.progress.service.impl.ExerciseAiReviewServiceImpl.FAILED;
import static com.kizuna.features.progress.service.impl.ExerciseAiReviewServiceImpl.PENDING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * FE-15 + FE-18: AI gợi ý chấm câu tự gõ — gia sư bấm mới chấm, trừ / hoàn lượt AI, quyền xem, chấm lại, thông báo.
 * Bộ thực thi chạy đồng bộ và không có giao dịch thật để test không chạm DB.
 */
class ExerciseAiReviewServiceImplTest {

    private static final String MANUAL = "{\"accepted\":[],\"sample\":\"わたしは〜です。\"}";
    private static final String WITH_KEY = "{\"accepted\":[\"はい\"]}";
    private static final BigDecimal FIVE = new BigDecimal("5.00");

    private ExerciseAiReviewRepository repository;
    private ExerciseAiClient client;
    private ClassroomService classroomService;
    private NotificationEvents notifications;
    private AiQuotaService quota;
    private ExerciseAiReviewServiceImpl service;

    private final UUID attemptId = UUID.randomUUID();
    private final UUID exerciseId = UUID.randomUUID();
    private final LocalDate today = LocalDate.of(2026, 11, 10);
    private Tutor tutor;
    private Learner learner;
    private LearningSpace space;

    @BeforeEach
    void setUp() {
        repository = mock(ExerciseAiReviewRepository.class);
        client = mock(ExerciseAiClient.class);
        classroomService = mock(ClassroomService.class);
        notifications = mock(NotificationEvents.class);
        ObjectMapper mapper = new ObjectMapper();
        quota = mock(AiQuotaService.class);
        service = new ExerciseAiReviewServiceImpl(repository, client, new ExerciseQuestionEngine(mapper), mapper,
                classroomService, notifications, quota, TransactionOperations.withoutTransaction(), Runnable::run,
                ProgressTestData.CLOCK);
        tutor = ProgressTestData.tutor();
        learner = ProgressTestData.learner();
        space = ProgressTestData.space(tutor, learner);
        when(classroomService.loadAccessibleSpace(any(), eq(space.getSpaceId()))).thenReturn(space);
        when(classroomService.loadGradableSpace(any(), eq(space.getSpaceId()))).thenReturn(space);
        when(repository.findAttempt(space.getSpaceId(), exerciseId, attemptId))
                .thenReturn(Optional.of(new AttemptRef(attemptId, "SUBMITTED")));
        when(repository.claim(any(), any())).thenReturn(true);
        when(repository.isPending(any(), any())).thenReturn(true);
        when(client.isConfigured()).thenReturn(true);
        when(quota.consumeOne(any())).thenReturn(today);
    }

    /** Gia sư của lớp bấm "Nhờ AI gợi ý chấm". */
    private List<ExerciseAiReviewResponse> request() {
        return service.request(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId);
    }

    private Candidate candidate(String type, String data, String response) {
        return candidate(type, data, response, null);
    }

    /** correct = kết quả máy chấm của FE-07 (null = máy chưa kết luận, câu chờ chấm). */
    private Candidate candidate(String type, String data, String response, Boolean correct) {
        return new Candidate(attemptId, UUID.randomUUID(), type, data, "Giới thiệu bản thân", FIVE, response,
                "Bài viết", null, correct);
    }

    private void queue(Candidate... items) {
        // Lần đầu: câu cần giữ chỗ; sau khi giữ chỗ không còn câu nào chưa giữ chỗ
        when(repository.findCandidates(attemptId)).thenReturn(List.of(items), List.of());
    }

    @Nested
    class Grading {

        @Test
        void writtenQuestionWithoutAnswerKeyIsGradedByAi() {
            Candidate c = candidate("WRITTEN", MANUAL, "{\"text\":\"わたしはアンです。\"}");
            queue(c);
            when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply(
                    "{\"score\": 4.1, \"feedback\": \"Đúng ý, thiếu です ở câu 2.\"}", "GEMINI:gemini-2.5-flash"));

            request();

            verify(repository).finish(eq(attemptId), eq(c.questionId()), eq(DONE),
                    argThat(s -> s.compareTo(new BigDecimal("4.00")) == 0), eq("Đúng ý, thiếu です ở câu 2."),
                    eq("GEMINI:gemini-2.5-flash"), isNull());
        }

        @Test
        void promptSentToAiContainsSampleAndLearnerAnswer() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"わたしはアンです。\"}"));
            when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply("{\"score\":5,\"feedback\":\"ok\"}", "m"));

            request();

            ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
            verify(client).complete(prompt.capture());
            assertThat(prompt.getValue()).contains("わたしは〜です。", "わたしはアンです。", "Giới thiệu bản thân");
        }

        @Test
        void choiceAndUnknownTypesAreSkipped() {
            queue(candidate("SINGLE_CHOICE", "{\"options\":[\"a\",\"b\"],\"correct\":0}", "{\"choice\":1}"),
                    candidate("UNKNOWN_TYPE", MANUAL, "{\"text\":\"x\"}"));

            request();

            verify(repository, never()).claim(any(), any());
            verify(client, never()).complete(anyString());
        }

        @Test
        void answersFinalizedByMachineAreNotSentToAi() {
            // Theo FE-07 (Linh): điền khuyết khớp đáp án / bỏ trống hết và tự luận kiểu cũ có đáp án đều chốt điểm, không chờ chấm
            Candidate matched = candidate("FILL_BLANK", "{\"text\":\"6時に ___ います\",\"answers\":[[\"起きて\"]],\"review\":true}",
                    "{\"blanks\":[\"起きて\"]}", true);
            Candidate allEmpty = candidate("FILL_BLANK", "{\"text\":\"___\",\"answers\":[[\"a\"]],\"review\":true}",
                    "{\"blanks\":[\"\"]}", false);
            Candidate oldWritten = candidate("WRITTEN", WITH_KEY, "{\"text\":\"いいえ\"}", false);
            queue(matched, allEmpty, oldWritten);

            request();

            verify(repository, never()).claim(any(), any());
            verify(client, never()).complete(anyString());
        }

        @Test
        void fillBlankNotMatchingKeyIsSentToAiWithTextBlanksAndAcceptedAnswers() {
            Candidate c = candidate("FILL_BLANK", "{\"text\":\"毎朝、6時に ___ います。\",\"answers\":[[\"起きて\",\"おきて\"]],\"review\":true}",
                    "{\"blanks\":[\"ために\"]}", null);
            queue(c);
            when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply("{\"score\": 0, \"feedback\": \"Sai từ.\"}", "m"));

            request();

            ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
            verify(client).complete(prompt.capture());
            assertThat(prompt.getValue()).contains("毎朝、6時に ___ います。", "chỗ 1: 起きて / おきて", "Chỗ 1: ために");
            verify(repository).finish(eq(attemptId), eq(c.questionId()), eq(DONE), argThat(s -> s.signum() == 0),
                    eq("Sai từ."), eq("m"), isNull());
        }

        @Test
        void fillBlankWithBlankWithoutAnswerIsSentToAiWithKnownAnswers() {
            // Ô 2 không có đáp án → câu luôn chờ chấm (needsManualGrading của FE-07)
            Candidate c = candidate("FILL_BLANK", "{\"text\":\"私は ___ を ___ ます\",\"answers\":[[\"りんご\"],[]],\"review\":true}",
                    "{\"blanks\":[\"りんご\",\"たべ\"]}", null);
            queue(c);
            when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply("{\"score\": 5, \"feedback\": \"Đúng.\"}", "m"));

            request();

            ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
            verify(client).complete(prompt.capture());
            assertThat(prompt.getValue()).contains("chỗ 1: りんご", "Chỗ 2: たべ");
        }

        @Test
        void fillBlankLeftEmptyGetsZeroWithoutAi() {
            Candidate c = candidate("FILL_BLANK", "{\"text\":\"___\",\"answers\":[[]],\"review\":true}", "{\"blanks\":[\"  \"]}", null);
            queue(c);

            request();

            verify(repository).finish(eq(attemptId), eq(c.questionId()), eq(DONE), argThat(s -> s.signum() == 0),
                    eq(ExerciseAiReviewServiceImpl.EMPTY_ANSWER_FEEDBACK), isNull(), isNull());
            verify(client, never()).complete(anyString());
        }

        @Test
        void emptyAnswerGetsZeroWithoutCallingAi() {
            Candidate c = candidate("WRITTEN", MANUAL, "{\"text\":\"   \"}");
            Candidate none = candidate("WRITTEN", MANUAL, null);
            queue(c, none);

            request();

            verify(repository).finish(eq(attemptId), eq(c.questionId()), eq(DONE),
                    argThat(s -> s.signum() == 0), eq(ExerciseAiReviewServiceImpl.EMPTY_ANSWER_FEEDBACK), isNull(), isNull());
            verify(repository).finish(eq(attemptId), eq(none.questionId()), eq(DONE),
                    argThat(s -> s.signum() == 0), anyString(), isNull(), isNull());
            verify(client, never()).complete(anyString());
        }

        @Test
        void questionClaimedByAnotherMachineIsNotSentToAi() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"abc\"}"));
            when(repository.claim(any(), any())).thenReturn(false);

            request();

            verify(client, never()).complete(anyString());
            verify(repository, never()).finish(any(), any(), any(), any(), any(), any(), any());
        }

        @Test
        void aiNotConfiguredOrDownMarksQuestionFailed() {
            Candidate c = candidate("WRITTEN", MANUAL, "{\"text\":\"abc\"}");
            queue(c);
            when(client.complete(anyString())).thenThrow(new ExerciseAiClient.AiUnavailableException("Chưa cấu hình khóa AI"));

            request();

            verify(repository).finish(attemptId, c.questionId(), FAILED, null, null, null, "Chưa cấu hình khóa AI");
        }

        @Test
        void outOfRangeScoreFromAiIsRejected() {
            Candidate c = candidate("WRITTEN", MANUAL, "{\"text\":\"abc\"}");
            queue(c);
            when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply("{\"score\": 9, \"feedback\": \"x\"}", "m"));

            request();

            verify(repository).finish(eq(attemptId), eq(c.questionId()), eq(FAILED), isNull(), isNull(), isNull(), anyString());
        }

        @Test
        void unexpectedErrorOnOneQuestionDoesNotStopOthers() {
            Candidate first = candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}");
            Candidate second = candidate("WRITTEN", MANUAL, "{\"text\":\"b\"}");
            queue(first, second);
            when(client.complete(anyString()))
                    .thenThrow(new IllegalStateException("boom"))
                    .thenReturn(new ExerciseAiClient.Reply("{\"score\": 3, \"feedback\": \"ok\"}", "m"));

            request();

            verify(repository).finish(eq(attemptId), eq(first.questionId()), eq(FAILED), isNull(), isNull(), isNull(), anyString());
            verify(repository).finish(eq(attemptId), eq(second.questionId()), eq(DONE), any(), eq("ok"), eq("m"), isNull());
        }

        @Test
        void aiNeverChangesOfficialScoresOrAttemptStatus() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"abc\"}"));
            when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply("{\"score\": 3, \"feedback\": \"ok\"}", "m"));

            request();

            // Chỉ ghi vào bảng gợi ý: repository FE-15 là chỗ ghi duy nhất, không có repository FE-07 nào được dùng
            verify(repository, atLeastOnce()).finish(any(), any(), any(), any(), any(), any(), any());
            verify(classroomService, never()).loadAccessibleSpace(any(), any());
        }

        @Test
        void missingTableGivesUnavailableAndChargesNothing() {
            when(repository.findCandidates(attemptId))
                    .thenThrow(new DataAccessResourceFailureException("relation does not exist"));

            assertThatThrownBy(ExerciseAiReviewServiceImplTest.this::request)
                    .isInstanceOfSatisfying(ClassroomException.class,
                            e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
            verify(quota, never()).consumeOne(any());
        }
    }

    @Nested
    class Quota {

        private void aiReplies(String json) {
            when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply(json, "m"));
        }

        @Test
        void onePressChargesExactlyOneTurnForTheWholeAttempt() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"), candidate("WRITTEN", MANUAL, "{\"text\":\"b\"}"));
            aiReplies("{\"score\": 3, \"feedback\": \"ok\"}");

            request();

            verify(quota, times(1)).consumeOne(any());
            verify(client, times(2)).complete(anyString());
            verify(quota, never()).refundOne(any(), any());
        }

        @Test
        void quotaIsChargedBeforeAnyAiCall() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"));
            aiReplies("{\"score\": 3, \"feedback\": \"ok\"}");

            request();

            var order = inOrder(repository, quota, client);
            order.verify(repository).lockAttempt(attemptId);
            order.verify(repository).claim(eq(attemptId), any());
            order.verify(quota).consumeOne(any());
            order.verify(client).complete(anyString());
        }

        @Test
        void noTurnChargedWhenNoQuestionNeedsAi() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"  \"}"));

            request();

            verify(quota, never()).consumeOne(any());
            verify(client, never()).complete(anyString());
        }

        @Test
        void noTurnChargedWhenQuestionsAreAlreadyClaimed() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"));
            when(repository.claim(any(), any())).thenReturn(false);

            request();

            verify(quota, never()).consumeOne(any());
            verify(client, never()).complete(anyString());
        }

        @Test
        void turnIsRefundedWhenAiGradesNothing() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"), candidate("WRITTEN", MANUAL, "{\"text\":\"b\"}"));
            when(client.complete(anyString())).thenThrow(new ExerciseAiClient.AiUnavailableException("timeout"));

            request();

            verify(quota).refundOne(tutor.getUser().getUserId(), today);
        }

        @Test
        void unlimitedAccountIsNeverRefunded() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"));
            when(quota.consumeOne(any())).thenReturn(null);
            when(client.complete(anyString())).thenThrow(new ExerciseAiClient.AiUnavailableException("timeout"));

            request();

            verify(quota).refundOne(any(), isNull());
        }

        @Test
        void turnIsKeptWhenAtLeastOneQuestionIsGraded() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"), candidate("WRITTEN", MANUAL, "{\"text\":\"b\"}"));
            when(client.complete(anyString()))
                    .thenThrow(new ExerciseAiClient.AiUnavailableException("timeout"))
                    .thenReturn(new ExerciseAiClient.Reply("{\"score\": 3, \"feedback\": \"ok\"}", "m"));

            request();

            verify(quota, never()).refundOne(any(), any());
        }

        @Test
        void exhaustedQuotaIsReturnedAs429AndNothingIsGraded() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"));
            when(quota.consumeOne(any())).thenThrow(new BusinessException(429,
                    "Bạn đã dùng hết 20 lượt AI hôm nay. Lượt sẽ được làm mới lúc 00:00 ngày mai."));

            assertThatThrownBy(ExerciseAiReviewServiceImplTest.this::request)
                    .isInstanceOfSatisfying(ClassroomException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                        assertThat(e.getMessage()).startsWith("Bạn đã dùng hết 20 lượt AI hôm nay");
                    });
            verify(client, never()).complete(anyString());
        }

        @Test
        void tutorWithoutAiInPlanGets403() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"));
            when(quota.consumeOne(any())).thenThrow(new BusinessException(403,
                    "Bạn cần đăng ký gói hội viên để sử dụng tính năng AI."));

            assertThatThrownBy(ExerciseAiReviewServiceImplTest.this::request)
                    .isInstanceOfSatisfying(ClassroomException.class,
                            e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        }

        @Test
        void aiNotConfiguredIsReportedBeforeChargingOrClaiming() {
            when(client.isConfigured()).thenReturn(false);

            assertThatThrownBy(ExerciseAiReviewServiceImplTest.this::request)
                    .isInstanceOfSatisfying(ClassroomException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                        assertThat(e.getMessage()).isEqualTo(ExerciseAiReviewServiceImpl.MSG_UNAVAILABLE);
                    });
            verify(repository, never()).claim(any(), any());
            verify(quota, never()).consumeOne(any());
        }

        @Test
        void gradedOrInProgressAttemptIsRejectedWithoutCharging() {
            when(repository.findAttempt(space.getSpaceId(), exerciseId, attemptId))
                    .thenReturn(Optional.of(new AttemptRef(attemptId, "GRADED")));
            assertThatThrownBy(ExerciseAiReviewServiceImplTest.this::request)
                    .isInstanceOf(ClassroomException.class).hasMessage(ExerciseAiReviewServiceImpl.MSG_GRADED);

            when(repository.findAttempt(space.getSpaceId(), exerciseId, attemptId))
                    .thenReturn(Optional.of(new AttemptRef(attemptId, "IN_PROGRESS")));
            assertThatThrownBy(ExerciseAiReviewServiceImplTest.this::request)
                    .isInstanceOf(ClassroomException.class).hasMessage(ExerciseAiReviewServiceImpl.MSG_NOT_SUBMITTED);

            verify(quota, never()).consumeOne(any());
            verify(repository, never()).lockAttempt(any());
        }

        @Test
        void questionRemovedWhileQueuedIsNotSentToAi() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"));
            when(repository.isPending(any(), any())).thenReturn(false);

            request();

            verify(client, never()).complete(anyString());
        }

        @Test
        void heartbeatKeepsRemainingQuestionsFromLookingStuck() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"), candidate("WRITTEN", MANUAL, "{\"text\":\"b\"}"));
            aiReplies("{\"score\": 3, \"feedback\": \"ok\"}");

            request();

            verify(repository, times(2)).touchPending(attemptId);
        }
    }

    @Nested
    class Notification {

        private final UUID tutorUserId = UUID.randomUUID();
        private final UUID spaceId = UUID.randomUUID();
        private final UUID exerciseId = UUID.randomUUID();

        @BeforeEach
        void target() {
            when(repository.findNotifyTarget(attemptId)).thenReturn(Optional.of(
                    new NotifyTarget(tutorUserId, "Nguyễn An", "Bài viết", spaceId, exerciseId)));
            when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply("{\"score\": 3, \"feedback\": \"ok\"}", "m"));
        }

        private ReviewRow row(String status) {
            return new ReviewRow(UUID.randomUUID(), status, null, null, ProgressTestData.NOW);
        }

        @Test
        void tutorIsNotifiedOnceWhenAllQuestionsOfAttemptAreDone() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"), candidate("WRITTEN", MANUAL, "{\"text\":\"b\"}"));
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(row(DONE), row(DONE)));

            request();

            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
            verify(notifications, times(1)).publish(eq("exercise-ai:" + attemptId), eq("ASSIGNMENT"),
                    eq(ExerciseAiReviewServiceImpl.NOTIFY_TITLE), content.capture(), path.capture(), eq(List.of(tutorUserId)));
            assertThat(content.getValue()).contains("Bài viết", "Nguyễn An", "2 câu");
            assertThat(path.getValue()).isEqualTo("/pages/exercise-editor/index.html?space=" + spaceId
                    + "&exercise=" + exerciseId + "&tab=bai-lam");
            assertThat(NotificationEvents.safePath(path.getValue())).isTrue();
        }

        @Test
        void failedQuestionsAreMentionedInNotification() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"));
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(row(DONE), row(FAILED)));

            request();

            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(notifications).publish(anyString(), anyString(), anyString(), content.capture(), anyString(), any());
            assertThat(content.getValue()).contains("1 câu AI chưa chấm được");
        }

        @Test
        void noNotificationWhileAQuestionIsStillPendingOrNotYetClaimed() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"));
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(row(DONE), row(PENDING)));

            request();
            verifyNoInteractions(notifications);

            // Còn câu cần AI chưa được giữ chỗ (ví dụ máy khác đang giữ) → chưa báo
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(row(DONE)));
            when(repository.findCandidates(attemptId)).thenReturn(List.of(candidate("WRITTEN", MANUAL, "{\"text\":\"c\"}")));
            when(repository.claim(any(), any())).thenReturn(false);
            request();
            verifyNoInteractions(notifications);
        }

        @Test
        void notificationErrorDoesNotFailGrading() {
            queue(candidate("WRITTEN", MANUAL, "{\"text\":\"a\"}"));
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(row(DONE)));
            doThrow(new IllegalArgumentException("bad")).when(notifications)
                    .publish(anyString(), anyString(), anyString(), anyString(), anyString(), any());

            request();
        }
    }

    @Nested
    class TutorAccess {

        @Test
        void tutorOfClassSeesSuggestionsWithVietnameseLabels() {
            UUID q1 = UUID.randomUUID();
            UUID q2 = UUID.randomUUID();
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(
                    new ReviewRow(q1, DONE, new BigDecimal("3.50"), "Tốt", ProgressTestData.NOW),
                    new ReviewRow(q2, FAILED, null, null, ProgressTestData.NOW)));

            List<ExerciseAiReviewResponse> list = service.list(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId);

            assertThat(list).extracting(ExerciseAiReviewResponse::statusLabel).containsExactly("AI đã gợi ý", "AI chưa chấm được");
            assertThat(list.get(0).suggestedScore()).isEqualByComparingTo("3.5");
            assertThat(list.get(1).suggestedScore()).isNull();
        }

        @Test
        void pendingWithoutProgressForMoreThan15MinutesIsShownAsFailed() {
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(
                    new ReviewRow(UUID.randomUUID(), PENDING, null, null, ProgressTestData.NOW.minusMinutes(16)),
                    new ReviewRow(UUID.randomUUID(), PENDING, null, null, ProgressTestData.NOW.minusMinutes(14))));

            List<ExerciseAiReviewResponse> list = service.list(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId);

            assertThat(list).extracting(ExerciseAiReviewResponse::status).containsExactly(FAILED, PENDING);
        }

        @Test
        void learnerAndOtherTutorCannotSeeSuggestions() {
            assertThatThrownBy(() -> service.list(ProgressTestData.asLearner(learner), space.getSpaceId(), exerciseId, attemptId))
                    .isInstanceOf(ClassroomException.class)
                    .hasMessage(ExerciseAiReviewServiceImpl.MSG_FORBIDDEN);
            assertThatThrownBy(() -> service.list(ProgressTestData.asTutor(ProgressTestData.tutor()), space.getSpaceId(), exerciseId, attemptId))
                    .isInstanceOf(ClassroomException.class)
                    .hasMessage(ExerciseAiReviewServiceImpl.MSG_FORBIDDEN);
            verify(repository, never()).findByAttempt(any());
        }

        @Test
        void attemptOfAnotherExerciseIsNotFound() {
            UUID other = UUID.randomUUID();

            assertThatThrownBy(() -> service.list(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, other))
                    .isInstanceOf(ClassroomException.class)
                    .hasMessage(ExerciseAiReviewServiceImpl.MSG_NOT_FOUND);
        }

        @Test
        void missingTableGivesFriendlyUnavailableError() {
            when(repository.findAttempt(any(), any(), any())).thenThrow(new DataAccessResourceFailureException("x"));

            assertThatThrownBy(() -> service.list(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId))
                    .isInstanceOfSatisfying(ClassroomException.class, e -> {
                        assertThat(e.getMessage()).isEqualTo(ExerciseAiReviewServiceImpl.MSG_UNAVAILABLE);
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    });
        }

        @Test
        void retryDeletesFailedAndStuckSuggestionsThenGradesRightAway() {
            Candidate again = candidate("WRITTEN", MANUAL, "{\"text\":\"abc\"}");
            when(repository.findCandidates(attemptId)).thenReturn(List.of(again), List.of());
            when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply("{\"score\": 3, \"feedback\": \"ok\"}", "m"));

            service.retry(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId);

            verify(classroomService).loadGradableSpace(any(), eq(space.getSpaceId()));
            var order = inOrder(repository, quota, client);
            order.verify(repository).deleteRetryable(attemptId, ProgressTestData.NOW.minusMinutes(15));
            order.verify(quota).consumeOne(any());
            order.verify(client).complete(anyString());
        }

        @Test
        void retryFollowsGradingPermissionOfClassroom() {
            when(classroomService.loadGradableSpace(any(), any()))
                    .thenThrow(ClassroomException.conflict("Lớp học không còn hoạt động nên không thể chấm điểm."));

            assertThatThrownBy(() -> service.retry(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId))
                    .isInstanceOf(ClassroomException.class);
            verify(repository, never()).deleteRetryable(any(), any());
        }

        @Test
        void retryOnAttemptInProgressIsRejected() {
            when(repository.findAttempt(space.getSpaceId(), exerciseId, attemptId))
                    .thenReturn(Optional.of(new AttemptRef(attemptId, "IN_PROGRESS")));

            assertThatThrownBy(() -> service.retry(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId))
                    .isInstanceOf(ClassroomException.class)
                    .hasMessage(ExerciseAiReviewServiceImpl.MSG_NOT_SUBMITTED);
            verify(repository, never()).deleteRetryable(any(), any());
        }
    }
}
