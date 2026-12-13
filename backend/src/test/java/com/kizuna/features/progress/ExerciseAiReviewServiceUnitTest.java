package com.kizuna.features.progress;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.payment.service.AiQuotaService;
import com.kizuna.features.progress.dto.ExerciseAiReviewResponse;
import com.kizuna.features.progress.repository.ExerciseAiReviewRepository;
import com.kizuna.features.progress.repository.ExerciseAiReviewRepository.AttemptRef;
import com.kizuna.features.progress.repository.ExerciseAiReviewRepository.Candidate;
import com.kizuna.features.progress.repository.ExerciseAiReviewRepository.ReviewRow;
import com.kizuna.features.progress.service.impl.ExerciseAiClient;
import com.kizuna.features.progress.service.impl.ExerciseAiReviewServiceImpl;
import com.kizuna.features.progress.util.ExerciseQuestionEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kizuna.features.progress.service.impl.ExerciseAiReviewServiceImpl.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của ExerciseAiReviewService (FE-15 AI gợi ý chấm câu tự gõ, FE-18 lượt AI). */
class ExerciseAiReviewServiceUnitTest {

    static final String MANUAL = "{\"accepted\":[],\"sample\":\"わたしは〜です。\"}";
    static final BigDecimal FIVE = new BigDecimal("5.00");

    ExerciseAiReviewRepository repository;
    ExerciseAiClient client;
    ClassroomService classroomService;
    AiQuotaService quota;
    ExerciseAiReviewServiceImpl service;
    final UUID attemptId = UUID.randomUUID();
    final UUID exerciseId = UUID.randomUUID();
    final LocalDate today = LocalDate.of(2026, 11, 10);
    Tutor tutor;
    Learner learner;
    LearningSpace space;

    @BeforeEach
    void setUp() {
        repository = mock(ExerciseAiReviewRepository.class);
        client = mock(ExerciseAiClient.class);
        classroomService = mock(ClassroomService.class);
        quota = mock(AiQuotaService.class);
        ObjectMapper mapper = new ObjectMapper();
        service = new ExerciseAiReviewServiceImpl(repository, client, new ExerciseQuestionEngine(mapper), mapper, classroomService,
                mock(NotificationEvents.class), quota, TransactionOperations.withoutTransaction(), Runnable::run, ProgressTestData.CLOCK);
        tutor = ProgressTestData.tutor();
        learner = ProgressTestData.learner();
        space = ProgressTestData.space(tutor, learner);
        when(classroomService.loadAccessibleSpace(any(), eq(space.getSpaceId()))).thenReturn(space);
        when(classroomService.loadGradableSpace(any(), eq(space.getSpaceId()))).thenReturn(space);
        when(repository.findAttempt(space.getSpaceId(), exerciseId, attemptId)).thenReturn(Optional.of(new AttemptRef(attemptId, "SUBMITTED")));
        when(repository.claim(any(), any())).thenReturn(true);
        when(repository.isPending(any(), any())).thenReturn(true);
        when(client.isConfigured()).thenReturn(true);
        when(quota.consumeOne(any())).thenReturn(today);
    }

    Candidate written(String response) {
        return new Candidate(attemptId, UUID.randomUUID(), "WRITTEN", MANUAL, "Giới thiệu bản thân", FIVE, response, "Bài viết", null, null);
    }

    void queue(Candidate... items) {
        when(repository.findCandidates(attemptId)).thenReturn(List.of(items), List.of());
    }

    void aiReplies(String json) {
        when(client.complete(anyString())).thenReturn(new ExerciseAiClient.Reply(json, "GEMINI:gemini-2.5-flash"));
    }

    List<ExerciseAiReviewResponse> request() {
        return service.request(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId);
    }

    List<ExerciseAiReviewResponse> retry() {
        return service.retry(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId);
    }

    List<ExerciseAiReviewResponse> list() {
        return service.list(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, attemptId);
    }

    @Nested
    class ListReviews {

        @Test
        void labels() {
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(
                    new ReviewRow(UUID.randomUUID(), DONE, new BigDecimal("3.50"), "Tốt", ProgressTestData.NOW),
                    new ReviewRow(UUID.randomUUID(), FAILED, null, null, ProgressTestData.NOW)));
            List<ExerciseAiReviewResponse> l = list();
            assertEquals(List.of("AI đã gợi ý", "AI chưa chấm được"), l.stream().map(ExerciseAiReviewResponse::statusLabel).toList());
            assertEquals(0, l.get(0).suggestedScore().compareTo(new BigDecimal("3.5")));
            assertNull(l.get(1).suggestedScore());
        }

        @Test
        void pending() {
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(
                    new ReviewRow(UUID.randomUUID(), PENDING, null, null, ProgressTestData.NOW.minusMinutes(1))));
            assertEquals("AI đang chấm", list().get(0).statusLabel());
        }

        @Test
        void stale() {
            when(repository.findByAttempt(attemptId)).thenReturn(List.of(
                    new ReviewRow(UUID.randomUUID(), PENDING, null, null, ProgressTestData.NOW.minusMinutes(16)),
                    new ReviewRow(UUID.randomUUID(), PENDING, null, null, ProgressTestData.NOW.minusMinutes(14))));
            assertEquals(List.of(FAILED, PENDING), list().stream().map(ExerciseAiReviewResponse::status).toList());
        }

        @Test
        void forbidden() {
            assertEquals(MSG_FORBIDDEN, withStatus(403, assertThrows(ClassroomException.class,
                    () -> service.list(ProgressTestData.asLearner(learner), space.getSpaceId(), exerciseId, attemptId))).getMessage());
            withStatus(403, assertThrows(ClassroomException.class,
                    () -> service.list(ProgressTestData.asTutor(ProgressTestData.tutor()), space.getSpaceId(), exerciseId, attemptId)));
            verify(repository, never()).findByAttempt(any());
        }

        @Test
        void notFound() {
            assertEquals(MSG_NOT_FOUND, withStatus(404, assertThrows(ClassroomException.class,
                    () -> service.list(ProgressTestData.asTutor(tutor), space.getSpaceId(), exerciseId, UUID.randomUUID()))).getMessage());
        }

        @Test
        void tableMissing() {
            when(repository.findAttempt(any(), any(), any())).thenThrow(new DataAccessResourceFailureException("x"));
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ClassroomException.class, this::callList).getStatus());
        }

        void callList() {
            list();
        }
    }

    @Nested
    class Request {

        @Test
        void grades() {
            Candidate c = written("{\"text\":\"わたしはアンです。\"}");
            queue(c);
            aiReplies("{\"score\": 4.1, \"feedback\": \"Đúng ý, thiếu です ở câu 2.\"}");
            request();
            verify(quota, times(1)).consumeOne(any());
            verify(repository).finish(eq(attemptId), eq(c.questionId()), eq(DONE), argThat(s -> s.compareTo(new BigDecimal("4.00")) == 0),
                    eq("Đúng ý, thiếu です ở câu 2."), eq("GEMINI:gemini-2.5-flash"), isNull());
        }

        @Test
        void oneTurnPerPress() {
            queue(written("{\"text\":\"a\"}"), written("{\"text\":\"b\"}"));
            aiReplies("{\"score\": 3, \"feedback\": \"ok\"}");
            request();
            verify(quota, times(1)).consumeOne(any());
            verify(client, times(2)).complete(anyString());
        }

        @Test
        void emptyAnswer() {
            Candidate c = written("{\"text\":\"  \"}");
            queue(c);
            request();
            verify(repository).finish(eq(attemptId), eq(c.questionId()), eq(DONE), any(), eq(EMPTY_ANSWER_FEEDBACK), isNull(), isNull());
            verifyNoInteractions(quota);
            verify(client, never()).complete(anyString());
        }

        @Test
        void refundWhenNothingGraded() {
            queue(written("{\"text\":\"a\"}"));
            when(client.complete(anyString())).thenThrow(new ExerciseAiClient.AiUnavailableException("timeout"));
            request();
            verify(quota).refundOne(any(), eq(today));
        }

        @Test
        void exhausted() {
            queue(written("{\"text\":\"a\"}"));
            when(quota.consumeOne(any())).thenThrow(new BusinessException(429, "Bạn đã dùng hết 20 lượt AI hôm nay. Lượt sẽ được làm mới lúc 00:00 ngày mai."));
            assertEquals(HttpStatus.TOO_MANY_REQUESTS, assertThrows(ClassroomException.class, this::press).getStatus());
            verify(client, never()).complete(anyString());
        }

        @Test
        void notConfigured() {
            when(client.isConfigured()).thenReturn(false);
            assertEquals(MSG_UNAVAILABLE, withStatus(503, assertThrows(ClassroomException.class, this::press)).getMessage());
            verify(repository, never()).claim(any(), any());
            verifyNoInteractions(quota);
        }

        @Test
        void wrongAttemptState() {
            when(repository.findAttempt(space.getSpaceId(), exerciseId, attemptId)).thenReturn(Optional.of(new AttemptRef(attemptId, "GRADED")));
            assertEquals(MSG_GRADED, withStatus(409, assertThrows(ClassroomException.class, this::press)).getMessage());
            when(repository.findAttempt(space.getSpaceId(), exerciseId, attemptId)).thenReturn(Optional.of(new AttemptRef(attemptId, "IN_PROGRESS")));
            assertEquals(MSG_NOT_SUBMITTED, withStatus(409, assertThrows(ClassroomException.class, this::press)).getMessage());
            verifyNoInteractions(quota);
        }

        void press() {
            request();
        }
    }

    @Nested
    class Retry {

        @Test
        void order() {
            queue(written("{\"text\":\"abc\"}"));
            aiReplies("{\"score\": 3, \"feedback\": \"ok\"}");
            retry();
            var o = inOrder(repository, quota, client);
            o.verify(repository).deleteRetryable(attemptId, ProgressTestData.NOW.minusMinutes(15));
            o.verify(quota).consumeOne(any());
            o.verify(client).complete(anyString());
        }

        @Test
        void savesResult() {
            Candidate c = written("{\"text\":\"abc\"}");
            queue(c);
            aiReplies("{\"score\": 3, \"feedback\": \"ok\"}");
            retry();
            verify(repository).finish(eq(attemptId), eq(c.questionId()), eq(DONE), argThat(s -> s.compareTo(new BigDecimal("3.00")) == 0),
                    eq("ok"), any(), isNull());
        }

        @Test
        void nothingToGrade() {
            when(repository.findCandidates(attemptId)).thenReturn(List.of());
            retry();
            verifyNoInteractions(quota);
            verify(client, never()).complete(anyString());
        }

        @Test
        void classClosed() {
            when(classroomService.loadGradableSpace(any(), any())).thenThrow(ClassroomException.conflict("Lớp học không còn hoạt động nên không thể chấm điểm."));
            withStatus(409, assertThrows(ClassroomException.class, this::press));
            verify(repository, never()).deleteRetryable(any(), any());
        }

        @Test
        void inProgress() {
            when(repository.findAttempt(space.getSpaceId(), exerciseId, attemptId)).thenReturn(Optional.of(new AttemptRef(attemptId, "IN_PROGRESS")));
            assertEquals(MSG_NOT_SUBMITTED, withStatus(409, assertThrows(ClassroomException.class, this::press)).getMessage());
            verify(repository, never()).deleteRetryable(any(), any());
        }

        @Test
        void noAiInPlan() {
            queue(written("{\"text\":\"abc\"}"));
            when(quota.consumeOne(any())).thenThrow(new BusinessException(403, "Bạn cần đăng ký gói hội viên để sử dụng tính năng AI."));
            assertEquals(HttpStatus.FORBIDDEN, assertThrows(ClassroomException.class, this::press).getStatus());
        }

        void press() {
            retry();
        }
    }

    /** Kiểm tra HTTP status của ClassroomException rồi trả lại chính lỗi đó để kiểm tra tiếp. */
    static ClassroomException withStatus(int status, ClassroomException e) {
        assertEquals(status, e.getStatus().value());
        return e;
    }
}
