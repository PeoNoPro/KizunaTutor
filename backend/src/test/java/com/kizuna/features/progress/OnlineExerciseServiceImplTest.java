package com.kizuna.features.progress;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.repository.LearningSpaceRepository;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.dto.ExerciseDtos.*;
import com.kizuna.features.progress.entity.*;
import com.kizuna.features.progress.repository.ExerciseAnswerRepository;
import com.kizuna.features.progress.repository.ExerciseAudioRepository;
import com.kizuna.features.progress.repository.ExerciseImageRepository;
import com.kizuna.features.progress.entity.ExerciseImage;
import com.kizuna.features.progress.repository.ExerciseAttemptRepository;
import com.kizuna.features.progress.repository.ExerciseQuestionRepository;
import com.kizuna.features.progress.repository.OnlineExerciseRepository;
import com.kizuna.features.progress.service.impl.OnlineExerciseServiceImpl;
import com.kizuna.features.progress.util.ExerciseQuestionEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;

import static com.kizuna.features.progress.ProgressTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bài làm trực tiếp: soạn đề, học viên làm, tự nộp khi hết giờ, chấm tự động / gia sư chấm, nhiều lượt.
 * Repository giả lập bằng danh sách trong bộ nhớ. "Bây giờ" có thể dời bằng {@link #clockAt}.
 */
class OnlineExerciseServiceImplTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private ClassroomService classrooms;
    private OnlineExerciseRepository exercises;
    private ExerciseQuestionRepository questions;
    private ExerciseAttemptRepository attempts;
    private ExerciseAnswerRepository answers;
    private LearningSpaceRepository spaces;
    private ExerciseAudioRepository audios;
    private final List<ExerciseAudio> audioStore = new ArrayList<>();
    private ExerciseImageRepository images;
    private final List<ExerciseImage> imageStore = new ArrayList<>();
    private OffsetDateTime now = NOW;
    private OnlineExerciseServiceImpl service;

    private LearningSpace space;
    private CurrentActor tutorActor;
    private CurrentActor learnerActor;
    private Learner learner;

    private final List<OnlineExercise> exStore = new ArrayList<>();
    private final List<ExerciseQuestion> qStore = new ArrayList<>();
    private final List<ExerciseAttempt> aStore = new ArrayList<>();
    private final List<ExerciseAnswer> ansStore = new ArrayList<>();

    @BeforeEach
    void setUp() {
        classrooms = mock(ClassroomService.class);
        exercises = mock(OnlineExerciseRepository.class);
        questions = mock(ExerciseQuestionRepository.class);
        attempts = mock(ExerciseAttemptRepository.class);
        answers = mock(ExerciseAnswerRepository.class);
        spaces = mock(LearningSpaceRepository.class);
        audios = mock(ExerciseAudioRepository.class);
        when(audios.findByAudioIdInAndSpaceId(any(), any())).thenAnswer(inv -> audioStore.stream()
                .filter(a -> inv.<Collection<UUID>>getArgument(0).contains(a.getAudioId())
                        && a.getSpaceId().equals(inv.getArgument(1))).toList());
        when(audios.findAllById(any())).thenAnswer(inv -> {
            List<UUID> ids = new ArrayList<>();
            inv.<Iterable<UUID>>getArgument(0).forEach(ids::add);
            return audioStore.stream().filter(a -> ids.contains(a.getAudioId())).toList();
        });
        images = mock(ExerciseImageRepository.class);
        when(images.findByImageIdInAndSpaceId(any(), any())).thenAnswer(inv -> imageStore.stream()
                .filter(i -> inv.<Collection<UUID>>getArgument(0).contains(i.getImageId())
                        && i.getSpaceId().equals(inv.getArgument(1))).toList());
        when(images.findAllById(any())).thenAnswer(inv -> {
            List<UUID> ids = new ArrayList<>();
            inv.<Iterable<UUID>>getArgument(0).forEach(ids::add);
            return imageStore.stream().filter(i -> ids.contains(i.getImageId())).toList();
        });
        build();

        Tutor tutor = tutor();
        learner = learner();
        space = space(tutor, learner);
        tutorActor = asTutor(tutor);
        learnerActor = asLearner(learner);
        when(classrooms.loadAccessibleSpace(any(), eq(space.getSpaceId()))).thenReturn(space);
        when(classrooms.loadManageableSpace(eq(tutorActor), eq(space.getSpaceId()))).thenReturn(space);
        when(classrooms.loadGradableSpace(eq(tutorActor), eq(space.getSpaceId()))).thenReturn(space);
        when(classrooms.loadGradableSpace(eq(learnerActor), eq(space.getSpaceId())))
                .thenThrow(ClassroomException.forbidden("Chỉ gia sư"));
        when(classrooms.loadManageableSpace(eq(learnerActor), eq(space.getSpaceId())))
                .thenThrow(ClassroomException.forbidden("Chỉ gia sư"));

        when(exercises.save(any(OnlineExercise.class))).thenAnswer(inv -> {
            OnlineExercise e = inv.getArgument(0);
            if (e.getExerciseId() == null) {
                e.setExerciseId(UUID.randomUUID());
                e.setCreatedAt(now);
                exStore.add(e);
            }
            return e;
        });
        when(exercises.findBySpace_SpaceIdOrderByCreatedAtDesc(any())).thenAnswer(inv -> List.copyOf(exStore));
        when(exercises.findByExerciseIdAndSpace_SpaceId(any(), any())).thenAnswer(inv -> exStore.stream()
                .filter(e -> e.getExerciseId().equals(inv.getArgument(0))).findFirst());
        doAnswer(inv -> exStore.remove(inv.<OnlineExercise>getArgument(0))).when(exercises).delete(any(OnlineExercise.class));

        when(questions.saveAll(any())).thenAnswer(inv -> {
            List<ExerciseQuestion> list = new ArrayList<>();
            inv.<Iterable<ExerciseQuestion>>getArgument(0).forEach(q -> {
                q.setQuestionId(UUID.randomUUID());
                qStore.add(q);
                list.add(q);
            });
            return list;
        });
        when(questions.findByExercise_ExerciseIdOrderByPositionAsc(any())).thenAnswer(inv -> qStore.stream()
                .filter(q -> q.getExercise().getExerciseId().equals(inv.getArgument(0)))
                .sorted(Comparator.comparing(ExerciseQuestion::getPosition)).toList());
        when(questions.findByExercise_ExerciseIdIn(any())).thenAnswer(inv -> List.copyOf(qStore));
        when(questions.deleteByExercise_ExerciseId(any())).thenAnswer(inv -> {
            qStore.removeIf(q -> q.getExercise().getExerciseId().equals(inv.getArgument(0)));
            return 1L;
        });

        when(attempts.save(any(ExerciseAttempt.class))).thenAnswer(inv -> {
            ExerciseAttempt a = inv.getArgument(0);
            if (a.getAttemptId() == null) {
                a.setAttemptId(UUID.randomUUID());
                aStore.add(a);
            }
            return a;
        });
        when(attempts.findByExercise_ExerciseIdOrderByAttemptNumberAsc(any())).thenAnswer(inv -> aStore.stream()
                .filter(a -> a.getExercise().getExerciseId().equals(inv.getArgument(0))).toList());
        when(attempts.findByExercise_ExerciseIdInOrderByAttemptNumberAsc(any())).thenAnswer(inv -> List.copyOf(aStore));
        when(attempts.findByAttemptIdAndExercise_ExerciseId(any(), any())).thenAnswer(inv -> aStore.stream()
                .filter(a -> a.getAttemptId().equals(inv.getArgument(0))).findFirst());
        when(attempts.existsByExercise_ExerciseId(any())).thenAnswer(inv -> aStore.stream()
                .anyMatch(a -> a.getExercise().getExerciseId().equals(inv.getArgument(0))));

        when(answers.save(any(ExerciseAnswer.class))).thenAnswer(inv -> {
            ExerciseAnswer x = inv.getArgument(0);
            if (x.getAnswerId() == null) {
                x.setAnswerId(UUID.randomUUID());
                ansStore.add(x);
            }
            return x;
        });
        when(answers.findByAttempt_AttemptId(any())).thenAnswer(inv -> ansStore.stream()
                .filter(x -> x.getAttempt().getAttemptId().equals(inv.getArgument(0))).toList());
        when(answers.findByAttempt_AttemptIdAndQuestionId(any(), any())).thenAnswer(inv -> ansStore.stream()
                .filter(x -> x.getAttempt().getAttemptId().equals(inv.getArgument(0))
                        && x.getQuestionId().equals(inv.getArgument(1))).findFirst());
    }

    private void build() {
        service = new OnlineExerciseServiceImpl(classrooms, exercises, questions, attempts, answers, spaces,
                new ExerciseQuestionEngine(mapper), audios, images, Clock.fixed(now.toInstant(), now.getOffset()));
    }

    private void clockAt(OffsetDateTime t) {
        now = t;
        build();
    }

    private JsonNode json(String s) {
        try {
            return mapper.readTree(s.replace('\'', '"'));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private QuestionInput q(ExerciseQuestionType type, String prompt, String points, String data) {
        return new QuestionInput(type, prompt, new BigDecimal(points), json(data));
    }

    private List<QuestionInput> autoQuestions() {
        return List.of(
                q(ExerciseQuestionType.SINGLE_CHOICE, "「本」の読み方は？", "2", "{'options':['ほん','き','ひと'],'correct':0}"),
                q(ExerciseQuestionType.FILL_BLANK, null, "3", "{'text':'私は りんごを ___。','answers':[['たべます','食べます']]}"),
                q(ExerciseQuestionType.MATCHING, "Nối", "5", "{'pairs':[{'left':'犬','right':'dog'},{'left':'猫','right':'cat'}]}"));
    }

    private ExerciseRequest request(String mode, Integer minutes, int maxAttempts, boolean show, boolean publish,
                                    List<QuestionInput> qs) {
        return new ExerciseRequest("Từ vựng bài 5", "Làm cẩn thận", null, NOW.plusDays(3), minutes, maxAttempts, mode,
                show, publish, qs);
    }

    private UUID publishAuto(Integer minutes, int maxAttempts, boolean show) {
        return service.create(tutorActor, space.getSpaceId(), request("AUTO", minutes, maxAttempts, show, true, autoQuestions()))
                .summary().exerciseId();
    }

    private void answerAllCorrect(UUID ex, AttemptView a) {
        for (AttemptQuestion item : a.questions()) {
            String r = switch (item.type()) {
                case SINGLE_CHOICE -> "{'choice':0}";
                case FILL_BLANK -> "{'blanks':['食べます']}";
                case MATCHING -> "{'matches':['dog','cat']}";
                default -> "{}";
            };
            service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), item.questionId(), json(r));
        }
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOf(ClassroomException.class)
                .extracting(e -> ((ClassroomException) e).getStatus()).isEqualTo(status);
    }

    // ---------------------------------------------------------------- soạn đề

    @Test
    void draftIsHiddenFromLearnerAndCanBeIncomplete() {
        ExerciseDetail d = service.create(tutorActor, space.getSpaceId(), request("AUTO", null, 1, true, false,
                List.of(q(ExerciseQuestionType.SINGLE_CHOICE, "", "1", "{'options':['a']}"))));
        assertThat(d.summary().state()).isEqualTo("DRAFT");
        assertThat(service.list(learnerActor, space.getSpaceId())).isEmpty();
        assertStatus(() -> service.detail(learnerActor, space.getSpaceId(), d.summary().exerciseId()), HttpStatus.NOT_FOUND);
        // Giao bài khi câu hỏi chưa đủ → báo đúng câu
        assertThatThrownBy(() -> service.update(tutorActor, space.getSpaceId(), d.summary().exerciseId(),
                request("AUTO", null, 1, true, true, List.of(q(ExerciseQuestionType.SINGLE_CHOICE, "Đề", "1", "{'options':['a','b']}")))))
                .hasMessage("Câu 1: chưa chọn đáp án đúng.");
    }

    @Test
    void completedClassKeepsExerciseWithClosingTimeOpenUntilItCloses() {
        UUID withClose = publishAuto(null, 2, true); // đóng sau 3 ngày
        UUID noClose = service.create(tutorActor, space.getSpaceId(), new ExerciseRequest("Ôn tập", null, null, null,
                null, 2, "AUTO", true, true, autoQuestions())).summary().exerciseId();
        // Khóa học vừa kết thúc
        space.setStatus(com.kizuna.features.classroom.entity.LearningSpaceStatus.COMPLETED);
        when(classrooms.isReadOnly(space)).thenReturn(true);

        assertThat(service.list(learnerActor, space.getSpaceId())).filteredOn(e -> e.exerciseId().equals(withClose))
                .singleElement().satisfies(e -> assertThat(e.canStart()).isTrue());
        assertThat(service.start(learnerActor, space.getSpaceId(), withClose).attemptId()).isNotNull();
        // Đề không đặt giờ đóng thì đóng luôn khi khóa kết thúc
        assertThatThrownBy(() -> service.start(learnerActor, space.getSpaceId(), noClose)).hasMessageContaining("Khóa học đã kết thúc");
        // Gia sư không sửa đề ở lớp đã hoàn thành
        assertThat(service.list(tutorActor, space.getSpaceId())).allSatisfy(e -> assertThat(e.canManage()).isFalse());
    }

    @Test
    void fillBlankMatchingAnswerIsGradedAtOnceOtherAnswersWaitForReview() {
        UUID ex = service.create(tutorActor, space.getSpaceId(), request("AUTO", null, 2, true, true, List.of(
                q(ExerciseQuestionType.FILL_BLANK, null, "2", "{'text':'毎朝 ___ を飲みます。','answers':[['牛乳']]}")))).summary().exerciseId();

        // Lượt 1: điền khớp đáp án → có điểm ngay
        AttemptView a1 = service.start(learnerActor, space.getSpaceId(), ex);
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a1.attemptId(), a1.questions().get(0).questionId(), json("{'blanks':['牛乳']}"));
        AttemptView done1 = service.submit(learnerActor, space.getSpaceId(), ex, a1.attemptId());
        assertThat(done1.status()).isEqualTo("GRADED");
        assertThat(done1.finalScore()).isEqualByComparingTo("2");

        // Lượt 2: điền khác đáp án → chờ chấm (AI gợi ý, gia sư duyệt), chưa có điểm
        AttemptView a2 = service.start(learnerActor, space.getSpaceId(), ex);
        UUID qid = a2.questions().get(0).questionId();
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a2.attemptId(), qid, json("{'blanks':['ミルク']}"));
        AttemptView done2 = service.submit(learnerActor, space.getSpaceId(), ex, a2.attemptId());
        assertThat(done2.status()).isEqualTo("SUBMITTED");
        assertThat(done2.finalScore()).isNull();
        assertThat(done2.questions().get(0).needsManualGrading()).isTrue();
        assertThat(done2.questions().get(0).score()).isNull();

        // Gia sư duyệt: cho 0 điểm vẫn tính là đã chấm (không bị coi là "giữ điểm máy")
        AttemptView graded = service.grade(tutorActor, space.getSpaceId(), ex, a2.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(qid, BigDecimal.ZERO, "Dùng 牛乳 theo bài học"))));
        assertThat(graded.status()).isEqualTo("GRADED");
        assertThat(graded.finalScore()).isEqualByComparingTo("0");
    }

    @Test
    void listForSpacesGivesSameSummariesAsPerClassList() {
        when(exercises.findBySpace_SpaceIdInOrderByCreatedAtDesc(any())).thenAnswer(inv -> List.copyOf(exStore));
        publishAuto(null, 2, true);
        service.create(tutorActor, space.getSpaceId(), request("AUTO", null, 1, true, false,
                List.of(q(ExerciseQuestionType.SINGLE_CHOICE, "", "1", "{'options':['a']}")))); // nháp

        // Gia sư thấy cả nháp, học viên chỉ thấy đề đã giao — giống hệt API theo lớp
        assertThat(service.listForSpaces(tutorActor, List.of(space)).get(space.getSpaceId()))
                .isEqualTo(service.list(tutorActor, space.getSpaceId())).hasSize(2);
        assertThat(service.listForSpaces(learnerActor, List.of(space)).get(space.getSpaceId()))
                .isEqualTo(service.list(learnerActor, space.getSpaceId())).hasSize(1);
        assertThat(service.listForSpaces(tutorActor, List.of())).isEmpty();
    }

    @Test
    void notOpenYetIsHiddenFromLearner() {
        service.create(tutorActor, space.getSpaceId(), new ExerciseRequest("Ngày mai", null, NOW.plusDays(1), null, null, 1,
                "AUTO", true, true, autoQuestions()));
        assertThat(service.list(tutorActor, space.getSpaceId())).singleElement()
                .extracting(ExerciseSummary::state).isEqualTo("NOT_OPEN");
        assertThat(service.list(learnerActor, space.getSpaceId())).isEmpty();
        clockAt(NOW.plusDays(1).plusMinutes(1));
        assertThat(service.list(learnerActor, space.getSpaceId())).singleElement()
                .extracting(ExerciseSummary::canStart).isEqualTo(true);
    }

    // ---------------------------------------------------------------- làm bài

    @Test
    void learnerDoesNotReceiveAnswersWhileDoingAndGetsScoreRightAfterSubmit() {
        UUID ex = publishAuto(30, 1, true);
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        assertThat(a.status()).isEqualTo("IN_PROGRESS");
        assertThat(a.remainingSeconds()).isEqualTo(30 * 60L);
        assertThat(a.questions()).allSatisfy(item -> {
            assertThat(item.correctAnswer()).isNull();
            assertThat(item.view().toString()).doesNotContain("correct").doesNotContain("answers");
        });

        answerAllCorrect(ex, a);
        // Chỉ sai câu nối cột 1 cặp → cả câu 0 điểm
        UUID matching = a.questions().get(2).questionId();
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), matching, json("{'matches':['cat','dog']}"));

        AttemptView done = service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThat(done.status()).isEqualTo("GRADED");
        assertThat(done.finalScore()).isEqualByComparingTo("5");
        assertThat(done.maxScore()).isEqualByComparingTo("10");
        assertThat(done.answersVisible()).isTrue();
        assertThat(done.questions().get(2).correct()).isFalse();
        assertThat(done.questions().get(0).correctAnswer().get("correct").asInt()).isEqualTo(0);

        // Nộp rồi không sửa được
        assertStatus(() -> service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), matching,
                json("{'matches':['dog','cat']}")), HttpStatus.CONFLICT);
    }

    @Test
    void closingThePageResumesTheSameAttemptWithSavedAnswersAndRemainingTime() {
        UUID ex = publishAuto(30, 1, true);
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), a.questions().get(0).questionId(), json("{'choice':0}"));

        clockAt(NOW.plusMinutes(12));
        AttemptView again = service.start(learnerActor, space.getSpaceId(), ex);
        assertThat(again.attemptId()).isEqualTo(a.attemptId());
        assertThat(again.attemptNumber()).isEqualTo(1);
        assertThat(again.remainingSeconds()).isEqualTo(18 * 60L);
        assertThat(again.questions().get(0).response().get("choice").asInt()).isZero();
        assertThat(aStore).hasSize(1);
    }

    @Test
    void timeoutAutoSubmitsWithSavedAnswersAndCountsTheAttempt() {
        UUID ex = publishAuto(30, 1, true);
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        answerAllCorrect(ex, a);

        clockAt(NOW.plusHours(2));
        ExerciseSummary s = service.list(learnerActor, space.getSpaceId()).get(0);
        assertThat(s.attemptsUsed()).isEqualTo(1);
        assertThat(s.inProgressAttemptId()).isNull();
        assertThat(s.bestScore()).isEqualByComparingTo("10");
        assertThat(s.canStart()).isFalse();
        AttemptView done = service.attempt(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThat(done.submitReason()).isEqualTo("TIMEOUT");
        assertThat(done.submittedAt()).isEqualTo(NOW.plusMinutes(30));
        assertStatus(() -> service.start(learnerActor, space.getSpaceId(), ex), HttpStatus.CONFLICT);
    }

    @Test
    void lateStartGetsOnlyTheTimeLeftUntilCloseAndIsAutoSubmittedAtCloseTime() {
        // Đề 30 phút, đóng sau 10 phút: bắt đầu ngay chỉ còn 10 phút, tới giờ đóng thì tự nộp (không phải nộp muộn)
        ExerciseDetail d = service.create(tutorActor, space.getSpaceId(), new ExerciseRequest("Bài", null, null,
                NOW.plusMinutes(10), 30, 1, "AUTO", true, true, autoQuestions()));
        UUID ex = d.summary().exerciseId();
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        assertThat(a.deadlineAt()).isEqualTo(NOW.plusMinutes(10));
        assertThat(a.remainingSeconds()).isEqualTo(600L);
        answerAllCorrect(ex, a);

        clockAt(NOW.plusMinutes(20));
        AttemptView done = service.attempt(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThat(done.status()).isEqualTo("GRADED");
        assertThat(done.submitReason()).isEqualTo("CLOSED");
        assertThat(done.submittedAt()).isEqualTo(NOW.plusMinutes(10));
        assertThat(done.late()).isFalse();
        // Sau giờ đóng đề không bắt đầu lượt mới được
        assertStatus(() -> service.start(learnerActor, space.getSpaceId(), ex), HttpStatus.CONFLICT);
    }

    @Test
    void earlyStartKeepsTheFullTimeLimitWhenCloseTimeIsLater() {
        // Đề 30 phút, đóng sau 2 giờ: làm đủ 30 phút, hết giờ thì tự nộp với lý do TIMEOUT
        ExerciseDetail d = service.create(tutorActor, space.getSpaceId(), new ExerciseRequest("Bài", null, null,
                NOW.plusHours(2), 30, 1, "AUTO", true, true, autoQuestions()));
        UUID ex = d.summary().exerciseId();
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        assertThat(a.deadlineAt()).isEqualTo(NOW.plusMinutes(30));
        assertThat(a.remainingSeconds()).isEqualTo(1800L);

        clockAt(NOW.plusMinutes(31));
        AttemptView done = service.attempt(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThat(done.submitReason()).isEqualTo("TIMEOUT");
        assertThat(done.submittedAt()).isEqualTo(NOW.plusMinutes(30));
    }

    @Test
    void multipleAttemptsTakeBestScoreAndHideAnswersWhenTutorTurnsThemOff() {
        UUID ex = publishAuto(null, 2, false);
        AttemptView first = service.start(learnerActor, space.getSpaceId(), ex);
        answerAllCorrect(ex, first);
        AttemptView r1 = service.submit(learnerActor, space.getSpaceId(), ex, first.attemptId());
        assertThat(r1.answersVisible()).isFalse();
        assertThat(r1.questions()).allSatisfy(item -> assertThat(item.correctAnswer()).isNull());
        assertThat(r1.questions().get(0).correct()).isTrue();

        AttemptView second = service.start(learnerActor, space.getSpaceId(), ex);
        assertThat(second.attemptNumber()).isEqualTo(2);
        service.submit(learnerActor, space.getSpaceId(), ex, second.attemptId()); // bỏ trống → 0 điểm
        ExerciseSummary s = service.list(learnerActor, space.getSpaceId()).get(0);
        assertThat(s.bestScore()).isEqualByComparingTo("10");
        assertThat(s.canStart()).isFalse();
        assertStatus(() -> service.start(learnerActor, space.getSpaceId(), ex), HttpStatus.CONFLICT);

        // Gia sư cho thêm 1 lượt bằng cách tăng số lượt; không được giảm dưới số lượt đã dùng
        assertThatThrownBy(() -> service.update(tutorActor, space.getSpaceId(), ex, request("AUTO", null, 1, false, true, autoQuestions())))
                .hasMessageContaining("2 trở lên");
        service.update(tutorActor, space.getSpaceId(), ex, request("AUTO", null, 3, true, true, autoQuestions()));
        AttemptView third = service.start(learnerActor, space.getSpaceId(), ex);
        assertThat(third.attemptNumber()).isEqualTo(3);
        // Đang làm lượt cuối thì chưa xem được đáp án các lượt trước (tránh mở lượt cũ chép đáp án)
        assertThat(service.attempt(learnerActor, space.getSpaceId(), ex, first.attemptId()).answersVisible()).isFalse();
        // Nộp xong lượt cuối (hết lượt) → bật hiện đáp án thì lượt cũ cũng xem được đáp án
        service.submit(learnerActor, space.getSpaceId(), ex, third.attemptId());
        assertThat(service.attempt(learnerActor, space.getSpaceId(), ex, first.attemptId()).answersVisible()).isTrue();
    }

    @Test
    void correctAnswersStayHiddenWhileLearnerCanStillRetry() {
        UUID ex = publishAuto(null, 2, true);
        AttemptView first = service.start(learnerActor, space.getSpaceId(), ex);
        AttemptView r1 = service.submit(learnerActor, space.getSpaceId(), ex, first.attemptId());
        // Còn 1 lượt: thấy đúng / sai nhưng chưa thấy đáp án
        assertThat(r1.answersVisible()).isFalse();
        assertThat(r1.answersLater()).isTrue();
        assertThat(r1.questions()).allSatisfy(item -> assertThat(item.correctAnswer()).isNull());
        assertThat(r1.questions().get(0).correct()).isFalse();

        AttemptView second = service.start(learnerActor, space.getSpaceId(), ex);
        AttemptView r2 = service.submit(learnerActor, space.getSpaceId(), ex, second.attemptId());
        assertThat(r2.answersVisible()).isTrue();
        assertThat(r2.answersLater()).isFalse();
        assertThat(service.attempt(learnerActor, space.getSpaceId(), ex, first.attemptId()).answersVisible()).isTrue();
    }

    @Test
    void correctAnswersShowOnceExerciseClosesEvenWithAttemptsLeft() {
        UUID ex = publishAuto(null, 3, true); // đóng đề sau 3 ngày
        AttemptView first = service.start(learnerActor, space.getSpaceId(), ex);
        assertThat(service.submit(learnerActor, space.getSpaceId(), ex, first.attemptId()).answersVisible()).isFalse();
        clockAt(NOW.plusDays(4));
        assertThat(service.attempt(learnerActor, space.getSpaceId(), ex, first.attemptId()).answersVisible()).isTrue();
    }

    @Test
    void questionsAreLockedOnceLearnerStarted() {
        UUID ex = publishAuto(null, 1, true);
        service.start(learnerActor, space.getSpaceId(), ex);
        // Thêm / xóa / đổi dạng câu → bị chặn
        List<QuestionInput> changed = List.of(q(ExerciseQuestionType.TRUE_FALSE, "Mới", "1", "{'correct':true}"));
        assertStatus(() -> service.update(tutorActor, space.getSpaceId(), ex, request("AUTO", null, 1, true, true, changed)),
                HttpStatus.BAD_REQUEST);
        // Đổi lựa chọn (không chỉ đáp án) → bị chặn
        List<QuestionInput> options = new ArrayList<>(autoQuestions());
        options.set(0, q(ExerciseQuestionType.SINGLE_CHOICE, "「本」の読み方は？", "2", "{'options':['ほん','き','くるま'],'correct':0}"));
        assertThatThrownBy(() -> service.update(tutorActor, space.getSpaceId(), ex, request("AUTO", null, 1, true, true, options)))
                .hasMessageContaining("chỉ sửa được đáp án đúng, điểm và đề bài");
        ExerciseDetail d = service.detail(tutorActor, space.getSpaceId(), ex);
        assertThat(d.questions()).hasSize(3);
        assertThat(d.summary().locked()).isTrue();
        assertStatus(() -> service.delete(tutorActor, space.getSpaceId(), ex), HttpStatus.CONFLICT);
    }

    @Test
    void tutorFixesWrongAnswerKeyAndSubmittedAttemptsAreRegraded() {
        UUID ex = publishAuto(null, 1, true);
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        answerAllCorrect(ex, a);
        // Học viên chọn "き" (vị trí 1) ở câu 1
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), a.questions().get(0).questionId(), json("{'choice':1}"));
        assertThat(service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId()).finalScore()).isEqualByComparingTo("8");
        List<UUID> idsBefore = qStore.stream().map(ExerciseQuestion::getQuestionId).toList();

        // Gia sư sửa đáp án câu 1 thành vị trí 1 và tăng điểm câu 3 lên 6 → lượt đã nộp được chấm lại
        List<QuestionInput> fixed = new ArrayList<>(autoQuestions());
        fixed.set(0, q(ExerciseQuestionType.SINGLE_CHOICE, "「本」の読み方は？(sửa đề)", "2", "{'options':['ほん','き','ひと'],'correct':1}"));
        fixed.set(2, q(ExerciseQuestionType.MATCHING, "Nối", "6", "{'pairs':[{'left':'犬','right':'dog'},{'left':'猫','right':'cat'}]}"));
        service.update(tutorActor, space.getSpaceId(), ex, request("AUTO", null, 1, true, true, fixed));

        AttemptView after = service.attempt(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThat(after.finalScore()).isEqualByComparingTo("11");
        assertThat(after.maxScore()).isEqualByComparingTo("11");
        assertThat(after.questions().get(0).correct()).isTrue();
        assertThat(after.questions().get(0).prompt()).isEqualTo("「本」の読み方は？(sửa đề)");
        assertThat(qStore.stream().map(ExerciseQuestion::getQuestionId).toList()).isEqualTo(idsBefore); // giữ mã câu
    }

    @Test
    void blankEssayIsScoredZeroWithoutWaitingForTutor() {
        List<QuestionInput> qs = List.of(
                q(ExerciseQuestionType.TRUE_FALSE, "犬は動物です", "2", "{'correct':true}"),
                q(ExerciseQuestionType.WRITTEN, "Giới thiệu bản thân", "8", "{}"));
        UUID ex = service.create(tutorActor, space.getSpaceId(), request("TUTOR", null, 1, true, true, qs)).summary().exerciseId();
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), a.questions().get(0).questionId(), json("{'value':true}"));
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), a.questions().get(1).questionId(), json("{'text':'   '}"));
        AttemptView done = service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThat(done.status()).isEqualTo("GRADED");
        assertThat(done.finalScore()).isEqualByComparingTo("2");
        assertThat(done.questions().get(1).needsManualGrading()).isFalse();
        assertThat(done.questions().get(1).correct()).isFalse();
    }

    @Test
    void learnerIsNotifiedWhenExerciseIsPublishedAndWhenTutorFinishesGrading() {
        com.kizuna.features.notification.service.NotificationEvents events =
                mock(com.kizuna.features.notification.service.NotificationEvents.class);
        service.setNotificationEvents(events);
        List<QuestionInput> qs = List.of(q(ExerciseQuestionType.WRITTEN, "Viết 3 câu", "10", "{}"));
        // Lưu nháp: không báo
        UUID ex = service.create(tutorActor, space.getSpaceId(), request("TUTOR", null, 1, true, false, qs)).summary().exerciseId();
        verify(events, never()).publish(any(), any(), any(), any(), any(), any());
        // Giao bài: báo 1 lần
        service.update(tutorActor, space.getSpaceId(), ex, request("TUTOR", null, 1, true, true, qs));
        verify(events).publish(eq("exercise:" + ex + ":published"), eq("ASSIGNMENT"), any(), any(), any(), any());

        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), a.questions().get(0).questionId(), json("{'text':'私は学生です。'}"));
        assertThat(service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId()).status()).isEqualTo("SUBMITTED");
        // Gia sư chấm xong câu tự luận → lượt "Đã chấm" → báo học viên có điểm
        service.grade(tutorActor, space.getSpaceId(), ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(a.questions().get(0).questionId(), new BigDecimal("7"), null))));
        verify(events).publish(eq("exercise-attempt:" + a.attemptId() + ":graded"), eq("ASSIGNMENT"), any(), any(), any(), any());
    }

    // ---------------------------------------------------------------- gia sư chấm

    @Test
    void essayWaitsForTutorThenTutorCanAdjustAnyScore() {
        List<QuestionInput> qs = List.of(
                q(ExerciseQuestionType.TRUE_FALSE, "犬は動物です", "2", "{'correct':true}"),
                q(ExerciseQuestionType.WRITTEN, "Giới thiệu bản thân", "8", "{'sample':'わたしは…'}"));
        UUID ex = service.create(tutorActor, space.getSpaceId(), request("TUTOR", null, 1, true, true, qs)).summary().exerciseId();
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), a.questions().get(0).questionId(), json("{'value':true}"));
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), a.questions().get(1).questionId(), json("{'text':'わたしは アン です'}"));
        AttemptView done = service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThat(done.status()).isEqualTo("SUBMITTED");
        assertThat(done.finalScore()).isNull();
        assertThat(done.autoScore()).isEqualByComparingTo("2");
        assertThat(service.list(learnerActor, space.getSpaceId()).get(0).pendingGrading()).isTrue();

        assertStatus(() -> service.grade(tutorActor, space.getSpaceId(), ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(a.questions().get(1).questionId(), new BigDecimal("9"), null)))),
                HttpStatus.BAD_REQUEST);
        AttemptView graded = service.grade(tutorActor, space.getSpaceId(), ex, a.attemptId(), new GradeAttemptRequest(List.of(
                new GradeItem(a.questions().get(1).questionId(), new BigDecimal("6.5"), "Thiếu phần sở thích"),
                new GradeItem(a.questions().get(0).questionId(), new BigDecimal("1"), null))));
        assertThat(graded.status()).isEqualTo("GRADED");
        assertThat(graded.finalScore()).isEqualByComparingTo("7.5");
        assertThat(graded.questions().get(1).tutorComment()).isEqualTo("Thiếu phần sở thích");

        // Gửi lại đúng điểm máy (2) cho câu máy chấm → không tính là gia sư sửa.
        AttemptView same = service.grade(tutorActor, space.getSpaceId(), ex, a.attemptId(), new GradeAttemptRequest(List.of(
                new GradeItem(a.questions().get(1).questionId(), new BigDecimal("6.5"), "Thiếu phần sở thích"),
                new GradeItem(a.questions().get(0).questionId(), new BigDecimal("2"), null))));
        assertThat(same.finalScore()).isEqualByComparingTo("8.5");
        assertThat(answerRows(a.attemptId(), a.questions().get(0).questionId()).getTutorScore()).isNull();
        assertStatus(() -> service.grade(learnerActor, space.getSpaceId(), ex, a.attemptId(), new GradeAttemptRequest(List.of())),
                HttpStatus.FORBIDDEN);
    }

    @Test
    void tutorCanChangeScoresOnlyWithinThreeDaysAfterTheAttemptFirstHadAScore() {
        List<QuestionInput> qs = List.of(q(ExerciseQuestionType.WRITTEN, "Viết 3 câu", "10", "{}"));
        UUID ex = service.create(tutorActor, space.getSpaceId(), request("TUTOR", null, 1, true, true, qs)).summary().exerciseId();
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        UUID qid = a.questions().get(0).questionId();
        service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(), qid, json("{'text':'私は学生です。'}"));
        AttemptView submitted = service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThat(submitted.regradeDeadline()).isNull();   // còn chờ chấm: chưa tính hạn

        AttemptView graded = service.grade(tutorActor, space.getSpaceId(), ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(qid, new BigDecimal("7"), null))));
        assertThat(graded.regradeDeadline()).isEqualTo(NOW.plusDays(3));

        clockAt(NOW.plusDays(3));   // đúng hạn: vẫn sửa được
        assertThat(service.grade(tutorActor, space.getSpaceId(), ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(qid, new BigDecimal("8"), null)))).finalScore())
                .isEqualByComparingTo("8");
        assertThat(service.attempt(tutorActor, space.getSpaceId(), ex, a.attemptId()).regradeDeadline())
                .isEqualTo(NOW.plusDays(3));   // sửa điểm không dời mốc

        clockAt(NOW.plusDays(3).plusMinutes(1));
        assertStatus(() -> service.grade(tutorActor, space.getSpaceId(), ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(qid, new BigDecimal("9"), null)))), HttpStatus.CONFLICT);
    }

    @Test
    void autoGradedAttemptStartsTheRegradeWindowWhenSubmitted() {
        UUID ex = publishAuto(null, 1, true);
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        answerAllCorrect(ex, a);
        AttemptView done = service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThat(done.status()).isEqualTo("GRADED");
        assertThat(done.regradeDeadline()).isEqualTo(NOW.plusDays(3));
    }

    @Test
    void scheduledExerciseIsAnnouncedWhenItOpensNotWhenPublished() {
        var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
        service.setNotificationEvents(events);
        ExerciseRequest later = new ExerciseRequest("Đề tuần sau", null, NOW.plusDays(1), NOW.plusDays(3), null, 1, "AUTO",
                true, true, autoQuestions());
        UUID ex = service.create(tutorActor, space.getSpaceId(), later).summary().exerciseId();
        verify(events, never()).publish(any(), any(), any(), any(), any(), any());   // chưa tới giờ mở: chưa báo

        clockAt(NOW.plusDays(1).plusMinutes(1));
        service.setNotificationEvents(events);
        OnlineExercise stored = exStore.stream().filter(e -> e.getExerciseId().equals(ex)).findFirst().orElseThrow();
        when(exercises.findOpenedWithoutNotice(now, now.minusDays(7))).thenReturn(List.of(stored));
        assertThat(service.notifyOpened()).isEqualTo(1);
        verify(events).publish(eq("exercise:" + ex + ":published"), eq("ASSIGNMENT"), any(), any(), any(), any());
    }

    private ExerciseAnswer answerRows(UUID attemptId, UUID questionId) {
        return answers.findByAttempt_AttemptId(attemptId).stream()
                .filter(x -> x.getQuestionId().equals(questionId)).findFirst().orElseThrow();
    }

    @Test
    void deletingAnExerciseTheLearnerHasSeenTellsTheLearner() {
        var events = mock(com.kizuna.features.notification.service.NotificationEvents.class);
        service.setNotificationEvents(events);
        UUID seen = publishAuto(null, 1, true);
        UUID draft = service.create(tutorActor, space.getSpaceId(), request("AUTO", null, 1, true, false, autoQuestions()))
                .summary().exerciseId();
        clearInvocations(events);

        service.delete(tutorActor, space.getSpaceId(), draft);
        verifyNoInteractions(events);

        service.delete(tutorActor, space.getSpaceId(), seen);
        verify(events).publish(eq("exercise:" + seen + ":deleted"), eq("ASSIGNMENT"), eq("Bài làm trực tiếp đã bị gỡ"),
                contains("Bạn không cần làm bài này nữa"), eq("/learner/my-courses"), any());
    }

    @Test
    void closeTimeMustNotBeAfterTheCourseEndDate() {
        when(classrooms.courseEndDate(space)).thenReturn(NOW.toLocalDate().plusDays(1));   // request() đóng đề NOW + 3 ngày
        assertFieldError(() -> service.create(tutorActor, space.getSpaceId(), request("AUTO", null, 1, true, true, autoQuestions())),
                "closesAt");
        when(classrooms.courseEndDate(space)).thenReturn(NOW.toLocalDate().plusDays(3));
        assertThat(service.create(tutorActor, space.getSpaceId(), request("AUTO", null, 1, true, true, autoQuestions()))).isNotNull();
    }

    // ---------------------------------------------------------------- ảnh của câu

    private QuestionInput withImage(UUID imageId) {
        return new QuestionInput(ExerciseQuestionType.SINGLE_CHOICE, "Đây là gì?", new BigDecimal("2"),
                json("{'options':['犬','猫'],'correct':0}"), null, null, null, imageId);
    }

    @Test
    void imageRemovedFromQuestionIsDeletedOnSaveAndImagesGoWithADeletedExercise() {
        var imageService = mock(com.kizuna.features.progress.service.ExerciseImageService.class);
        service.setImageService(imageService);
        ExerciseImage img = ExerciseImage.builder().imageId(UUID.randomUUID()).spaceId(space.getSpaceId())
                .fileName("cho.png").fileSize(100L).contentType("image/png").build();
        imageStore.add(img);
        UUID ex = service.create(tutorActor, space.getSpaceId(), request("AUTO", null, 1, true, false, List.of(withImage(img.getImageId()))))
                .summary().exerciseId();
        assertThat(img.getExerciseId()).isEqualTo(ex);
        verify(imageService, never()).deleteImages(any());

        // Lưu nháp lại, giữ ảnh → không xóa
        service.update(tutorActor, space.getSpaceId(), ex, request("AUTO", null, 1, true, false, List.of(withImage(img.getImageId()))));
        verify(imageService, never()).deleteImages(any());

        // Bỏ ảnh khỏi câu rồi lưu → xóa luôn ảnh đó
        service.update(tutorActor, space.getSpaceId(), ex, request("AUTO", null, 1, true, false, List.of(withImage(null))));
        verify(imageService).deleteImages(List.of(img.getImageId()));

        // Xóa bài → xóa ảnh còn gắn với bài
        ExerciseImage other = ExerciseImage.builder().imageId(UUID.randomUUID()).spaceId(space.getSpaceId()).exerciseId(ex)
                .fileName("meo.png").fileSize(100L).contentType("image/png").build();
        when(images.findByExerciseId(ex)).thenReturn(List.of(other));
        service.delete(tutorActor, space.getSpaceId(), ex);
        verify(imageService).deleteImages(List.of(other.getImageId()));
    }

    // ---------------------------------------------------------------- câu nghe (file MP3)

    private ExerciseAudio uploadedAudio(UUID exerciseId) {
        ExerciseAudio a = ExerciseAudio.builder().audioId(UUID.randomUUID()).spaceId(space.getSpaceId())
                .exerciseId(exerciseId).fileName("bai-nghe-1.mp3").fileSize(123_456L)
                .contentType("audio/mpeg").storageKey("audio/" + UUID.randomUUID() + ".mp3").build();
        audioStore.add(a);
        return a;
    }

    private QuestionInput listening(UUID audioId, Integer maxPlays) {
        return new QuestionInput(ExerciseQuestionType.SINGLE_CHOICE, "Nghe và chọn đáp án đúng", new BigDecimal("2"),
                json("{'options':['駅','学校','病院'],'correct':1}"), audioId, maxPlays);
    }

    // ---------------------------------------------------------------- giá trị biên của cài đặt bài (FR-7.2.3)

    private ExerciseRequest settings(String title, OffsetDateTime opens, OffsetDateTime closes, Integer minutes,
                                     Integer maxAttempts, boolean publish) {
        return new ExerciseRequest(title, null, opens, closes, minutes, maxAttempts, null, true, publish, autoQuestions());
    }

    private void assertFieldError(Runnable call, String field) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ClassroomException.class,
                e -> assertThat(e.getFieldErrors()).containsKey(field));
    }

    @Test
    void titleIsRequiredAndAtMost150Characters() {
        UUID sid = space.getSpaceId();
        assertThat(service.create(tutorActor, sid, settings("a".repeat(150), null, null, null, 1, false)).summary().title())
                .hasSize(150);
        assertFieldError(() -> service.create(tutorActor, sid, settings("a".repeat(151), null, null, null, 1, false)), "title");
        assertFieldError(() -> service.create(tutorActor, sid, settings("   ", null, null, null, 1, false)), "title");
    }

    @Test
    void attemptsFrom1To20AndTimeLimitFrom1To600MinutesOrUnlimited() {
        UUID sid = space.getSpaceId();
        assertThat(service.create(tutorActor, sid, settings("Bài", null, null, 1, 1, false)).summary().maxAttempts()).isEqualTo(1);
        ExerciseSummary max = service.create(tutorActor, sid, settings("Bài", null, null, 600, 20, false)).summary();
        assertThat(max.maxAttempts()).isEqualTo(20);
        assertThat(max.timeLimitMinutes()).isEqualTo(600);
        assertThat(service.create(tutorActor, sid, settings("Bài", null, null, null, 1, false)).summary().timeLimitMinutes())
                .as("để trống = không giới hạn").isNull();

        assertFieldError(() -> service.create(tutorActor, sid, settings("Bài", null, null, null, 0, false)), "maxAttempts");
        assertFieldError(() -> service.create(tutorActor, sid, settings("Bài", null, null, null, 21, false)), "maxAttempts");
        assertFieldError(() -> service.create(tutorActor, sid, settings("Bài", null, null, 0, 1, false)), "timeLimitMinutes");
        assertFieldError(() -> service.create(tutorActor, sid, settings("Bài", null, null, 601, 1, false)), "timeLimitMinutes");
    }

    @Test
    void closeTimeMustBeAfterOpenTimeAndInTheFutureWhenPublishing() {
        UUID sid = space.getSpaceId();
        assertFieldError(() -> service.create(tutorActor, sid, settings("Bài", NOW.plusDays(2), NOW.plusDays(1), null, 1, false)),
                "closesAt");
        assertFieldError(() -> service.create(tutorActor, sid, settings("Bài", NOW.plusDays(1), NOW.plusDays(1), null, 1, false)),
                "closesAt");
        assertFieldError(() -> service.create(tutorActor, sid, settings("Bài", null, NOW.minusMinutes(1), null, 1, true)), "closesAt");
        assertThat(service.create(tutorActor, sid, settings("Bài", NOW.plusHours(1), NOW.plusDays(1), null, 1, true)).summary().state())
                .isEqualTo("NOT_OPEN");
    }

    @Test
    void learnerCannotStartMoreAttemptsThanAllowedNorAfterTheExerciseIsClosed() {
        UUID ex = publishAuto(null, 1, true);
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertThatThrownBy(() -> service.start(learnerActor, space.getSpaceId(), ex))
                .isInstanceOf(ClassroomException.class).hasMessageContaining("hết 1 lượt");

        UUID other = publishAuto(null, 3, true);
        clockAt(NOW.plusDays(4)); // request() đặt giờ đóng đề sau 3 ngày
        assertThatThrownBy(() -> service.start(learnerActor, space.getSpaceId(), other))
                .isInstanceOf(ClassroomException.class).hasMessageContaining("Đề đã đóng");
    }

    // ---------------------------------------------------------------- chấm bài trực tiếp (FR-7.4.1) và phân quyền (NFR-1)

    @Test
    void tutorScoreMustBeBetweenZeroAndThePointsOfTheQuestionAndCommentAtMost5000Chars() {
        UUID ex = publishAuto(null, 1, true);
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId());
        UUID first = a.questions().get(0).questionId(); // 2 điểm
        UUID sid = space.getSpaceId();

        assertFieldError(() -> service.grade(tutorActor, sid, ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(first, new BigDecimal("-0.5"), null)))), "grade");
        assertFieldError(() -> service.grade(tutorActor, sid, ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(first, new BigDecimal("2.01"), null)))), "grade");
        assertFieldError(() -> service.grade(tutorActor, sid, ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(first, null, "x".repeat(5001))))), "grade");
        assertStatus(() -> service.grade(tutorActor, sid, ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(UUID.randomUUID(), BigDecimal.ONE, null)))), HttpStatus.NOT_FOUND);

        // Biên hợp lệ: 0 và đúng bằng điểm tối đa của câu; gia sư sửa điểm máy → học viên thấy điểm gia sư
        AttemptView zero = service.grade(tutorActor, sid, ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(first, BigDecimal.ZERO, "x".repeat(5000)))));
        assertThat(zero.questions().get(0).score()).isEqualByComparingTo("0");
        AttemptView full = service.grade(tutorActor, sid, ex, a.attemptId(),
                new GradeAttemptRequest(List.of(new GradeItem(first, new BigDecimal("2"), null))));
        assertThat(full.questions().get(0).score()).isEqualByComparingTo("2");
        assertThat(service.attempt(learnerActor, sid, ex, a.attemptId()).questions().get(0).score()).isEqualByComparingTo("2");
    }

    @Test
    void attemptInProgressCannotBeGradedAndLearnerCannotCreateOrEditExercises() {
        UUID ex = publishAuto(null, 1, true);
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        assertStatus(() -> service.grade(tutorActor, space.getSpaceId(), ex, a.attemptId(), new GradeAttemptRequest(List.of())),
                HttpStatus.CONFLICT);
        assertStatus(() -> service.create(learnerActor, space.getSpaceId(), request("AUTO", null, 1, true, true, autoQuestions())),
                HttpStatus.FORBIDDEN);
        assertStatus(() -> service.update(learnerActor, space.getSpaceId(), ex, request("AUTO", null, 1, true, true, autoQuestions())),
                HttpStatus.FORBIDDEN);
        assertStatus(() -> service.delete(learnerActor, space.getSpaceId(), ex), HttpStatus.FORBIDDEN);
        // Gia sư không làm bài thay học viên
        assertStatus(() -> service.start(tutorActor, space.getSpaceId(), ex), HttpStatus.FORBIDDEN);
    }

    @Test
    void answersCannotBeChangedAfterSubmitting() {
        UUID ex = publishAuto(null, 1, true);
        AttemptView a = service.start(learnerActor, space.getSpaceId(), ex);
        service.submit(learnerActor, space.getSpaceId(), ex, a.attemptId());
        assertStatus(() -> service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(),
                a.questions().get(0).questionId(), json("{'choice':0}")), HttpStatus.CONFLICT);
        assertStatus(() -> service.saveAnswer(learnerActor, space.getSpaceId(), ex, a.attemptId(),
                UUID.randomUUID(), json("{'choice':0}")), HttpStatus.CONFLICT);
    }
}
