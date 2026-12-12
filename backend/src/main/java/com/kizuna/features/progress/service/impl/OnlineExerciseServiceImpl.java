package com.kizuna.features.progress.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.kizuna.core.entity.User;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.repository.LearningSpaceRepository;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.dto.ExerciseDtos.*;
import com.kizuna.features.progress.entity.ExerciseAnswer;
import com.kizuna.features.progress.entity.ExerciseAudio;
import com.kizuna.features.progress.entity.ExerciseImage;
import com.kizuna.features.progress.repository.ExerciseAudioRepository;
import com.kizuna.features.progress.repository.ExerciseImageRepository;
import com.kizuna.features.progress.entity.ExerciseAttempt;
import com.kizuna.features.progress.entity.ExerciseQuestion;
import com.kizuna.features.progress.entity.ExerciseQuestionType;
import com.kizuna.features.progress.entity.OnlineExercise;
import com.kizuna.features.progress.repository.ExerciseAnswerRepository;
import com.kizuna.features.progress.repository.ExerciseAttemptRepository;
import com.kizuna.features.progress.repository.ExerciseQuestionRepository;
import com.kizuna.features.progress.repository.OnlineExerciseRepository;
import com.kizuna.features.progress.service.OnlineExerciseService;
import com.kizuna.features.progress.util.AssignmentRules;
import com.kizuna.features.progress.util.ExerciseQuestionEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Bài làm trực tiếp (FE-07).
 * - Gia sư của lớp (gói còn hiệu lực, lớp đang hoạt động) soạn / sửa / xóa đề; lưu nháp hoặc giao bài.
 * - Đã có học viên làm bài thì khóa câu hỏi, đáp án, thời gian làm bài và cách chấm; vẫn sửa được tiêu đề,
 *   hướng dẫn, giờ mở / đóng đề, số lượt làm (không nhỏ hơn số lượt đã dùng) và tùy chọn hiện đáp án.
 * - Học viên chỉ thấy bài đã giao và đã tới giờ mở. Một lượt được tính từ lúc bắt đầu; tắt trang thì làm tiếp lượt đó.
 * - Hết giờ làm bài (hoặc đóng đề với bài không giới hạn thời gian) thì tự nộp với các câu đã lưu;
 *   việc tự nộp được thực hiện ngay khi có bất kỳ ai mở bài / danh sách.
 * - Chấm: đúng hết mới có điểm; câu tự luận không có đáp án sẵn chờ gia sư chấm. Nhiều lượt → lấy điểm cao nhất.
 */
@Service
public class OnlineExerciseServiceImpl implements OnlineExerciseService {

    static final int TITLE_MAX = 150;
    static final int INSTRUCTIONS_MAX = 5000;
    static final int MAX_QUESTIONS = 200;
    static final int MAX_ATTEMPTS = 20;
    static final int MAX_TIME_LIMIT = 600;
    static final int RESPONSE_MAX = 20000;
    static final int COMMENT_MAX = 5000;
    /** Cho phép chậm vài giây khi lưu / nộp do đường truyền. */
    static final long GRACE_SECONDS = 30;
    static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ClassroomService classroomService;
    private final OnlineExerciseRepository exercises;
    private final ExerciseQuestionRepository questions;
    private final ExerciseAttemptRepository attempts;
    private final ExerciseAnswerRepository answers;
    private final LearningSpaceRepository spaces;
    private final ExerciseQuestionEngine engine;
    /** File nghe của câu hỏi; null trong test không dùng file nghe. */
    private final ExerciseAudioRepository audios;
    /** Ảnh minh họa của câu hỏi; null trong test không dùng ảnh. */
    private final ExerciseImageRepository images;
    private final Clock clock;

    @Autowired
    public OnlineExerciseServiceImpl(ClassroomService classroomService, OnlineExerciseRepository exercises,
                                     ExerciseQuestionRepository questions, ExerciseAttemptRepository attempts,
                                     ExerciseAnswerRepository answers, LearningSpaceRepository spaces,
                                     ExerciseQuestionEngine engine, ExerciseAudioRepository audios,
                                     ExerciseImageRepository images) {
        this(classroomService, exercises, questions, attempts, answers, spaces, engine, audios, images, Clock.system(VN));
    }

    public OnlineExerciseServiceImpl(ClassroomService classroomService, OnlineExerciseRepository exercises,
                                     ExerciseQuestionRepository questions, ExerciseAttemptRepository attempts,
                                     ExerciseAnswerRepository answers, LearningSpaceRepository spaces,
                                     ExerciseQuestionEngine engine, ExerciseAudioRepository audios) {
        this(classroomService, exercises, questions, attempts, answers, spaces, engine, audios, null, Clock.system(VN));
    }

    public OnlineExerciseServiceImpl(ClassroomService classroomService, OnlineExerciseRepository exercises,
                                     ExerciseQuestionRepository questions, ExerciseAttemptRepository attempts,
                                     ExerciseAnswerRepository answers, LearningSpaceRepository spaces,
                                     ExerciseQuestionEngine engine, Clock clock) {
        this(classroomService, exercises, questions, attempts, answers, spaces, engine, null, null, clock);
    }

    public OnlineExerciseServiceImpl(ClassroomService classroomService, OnlineExerciseRepository exercises,
                                     ExerciseQuestionRepository questions, ExerciseAttemptRepository attempts,
                                     ExerciseAnswerRepository answers, LearningSpaceRepository spaces,
                                     ExerciseQuestionEngine engine, ExerciseAudioRepository audios, Clock clock) {
        this(classroomService, exercises, questions, attempts, answers, spaces, engine, audios, null, clock);
    }

    public OnlineExerciseServiceImpl(ClassroomService classroomService, OnlineExerciseRepository exercises,
                                     ExerciseQuestionRepository questions, ExerciseAttemptRepository attempts,
                                     ExerciseAnswerRepository answers, LearningSpaceRepository spaces,
                                     ExerciseQuestionEngine engine, ExerciseAudioRepository audios,
                                     ExerciseImageRepository images, Clock clock) {
        this.classroomService = classroomService;
        this.exercises = exercises;
        this.questions = questions;
        this.attempts = attempts;
        this.answers = answers;
        this.spaces = spaces;
        this.engine = engine;
        this.audios = audios;
        this.images = images;
        this.clock = clock;
    }

    // ================================================================== xem

    @Override
    @Transactional
    public List<ExerciseSummary> list(CurrentActor actor, UUID spaceId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        OffsetDateTime now = now();
        boolean tutor = isTutorOf(actor, space);
        List<OnlineExercise> all = exercises.findBySpace_SpaceIdOrderByCreatedAtDesc(spaceId).stream()
                .filter(e -> tutor || visibleToLearner(e, now))
                .toList();
        if (all.isEmpty()) return List.of();
        List<UUID> ids = all.stream().map(OnlineExercise::getExerciseId).toList();
        Map<UUID, List<ExerciseQuestion>> qs = questions.findByExercise_ExerciseIdIn(ids).stream()
                .collect(Collectors.groupingBy(q -> q.getExercise().getExerciseId()));
        Map<UUID, List<ExerciseAttempt>> as = attempts.findByExercise_ExerciseIdInOrderByAttemptNumberAsc(ids).stream()
                .collect(Collectors.groupingBy(a -> a.getExercise().getExerciseId()));
        boolean readOnly = classroomService.isReadOnly(space);
        return all.stream().map(e -> {
            List<ExerciseQuestion> eq = sorted(qs.getOrDefault(e.getExerciseId(), List.of()));
            List<ExerciseAttempt> ea = as.getOrDefault(e.getExerciseId(), List.of());
            ea.forEach(a -> finalizeIfDue(a, e, eq, now));
            return toSummary(e, eq, ea, tutor, readOnly && (tutor || !openAfterCourse(space, e)), now);
        }).toList();
    }

    @Override
    public Map<UUID, List<ExerciseSummary>> listForSpaces(CurrentActor actor, List<LearningSpace> spaces) {
        if (spaces.isEmpty()) return Map.of();
        OffsetDateTime now = now();
        Map<UUID, LearningSpace> spaceById = new LinkedHashMap<>();
        spaces.forEach(sp -> spaceById.putIfAbsent(sp.getSpaceId(), sp));
        Map<UUID, List<ExerciseSummary>> result = new LinkedHashMap<>();
        spaceById.keySet().forEach(id -> result.put(id, new ArrayList<>()));
        List<OnlineExercise> all = exercises.findBySpace_SpaceIdInOrderByCreatedAtDesc(spaceById.keySet()).stream()
                .filter(e -> spaceById.containsKey(e.getSpace().getSpaceId()))
                .filter(e -> isTutorOf(actor, spaceById.get(e.getSpace().getSpaceId())) || visibleToLearner(e, now))
                .toList();
        if (all.isEmpty()) return result;
        List<UUID> ids = all.stream().map(OnlineExercise::getExerciseId).toList();
        Map<UUID, List<ExerciseQuestion>> qs = questions.findByExercise_ExerciseIdIn(ids).stream()
                .collect(Collectors.groupingBy(q -> q.getExercise().getExerciseId()));
        Map<UUID, List<ExerciseAttempt>> as = attempts.findByExercise_ExerciseIdInOrderByAttemptNumberAsc(ids).stream()
                .collect(Collectors.groupingBy(a -> a.getExercise().getExerciseId()));
        for (OnlineExercise e : all) {
            LearningSpace space = spaceById.get(e.getSpace().getSpaceId());
            boolean tutor = isTutorOf(actor, space);
            List<ExerciseQuestion> eq = sorted(qs.getOrDefault(e.getExerciseId(), List.of()));
            List<ExerciseAttempt> ea = as.getOrDefault(e.getExerciseId(), List.of());
            ea.forEach(a -> finalizeIfDue(a, e, eq, now));
            boolean readOnly = classroomService.isReadOnly(space);
            result.get(space.getSpaceId()).add(toSummary(e, eq, ea, tutor, readOnly && (tutor || !openAfterCourse(space, e)), now));
        }
        return result;
    }

    @Override
    @Transactional
    public ExerciseDetail detail(CurrentActor actor, UUID spaceId, UUID exerciseId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        OffsetDateTime now = now();
        boolean tutor = isTutorOf(actor, space);
        OnlineExercise e = find(exerciseId, spaceId);
        if (!tutor) {
            requireLearnerOf(actor, space);
            if (!visibleToLearner(e, now)) throw notFound();
        }
        List<ExerciseQuestion> eq = questions.findByExercise_ExerciseIdOrderByPositionAsc(exerciseId);
        List<ExerciseAttempt> ea = attempts.findByExercise_ExerciseIdOrderByAttemptNumberAsc(exerciseId);
        ea.forEach(a -> finalizeIfDue(a, e, eq, now));
        ExerciseSummary summary = toSummary(e, eq, ea, tutor,
                classroomService.isReadOnly(space) && (tutor || !openAfterCourse(space, e)), now);
        List<QuestionDetail> details = tutor ? eq.stream().map(q -> new QuestionDetail(q.getQuestionId(), q.getPosition(),
                q.getType(), q.getPrompt(), q.getPoints(), withoutAudio(engine.read(q.getData())), audioOf(q),
                listeningOf(q), imageOf(q))).toList() : null;
        return new ExerciseDetail(summary, e.getInstructions(), details);
    }

    // ================================================================== gia sư soạn đề

    @Override
    @Transactional
    public ExerciseDetail create(CurrentActor actor, UUID spaceId, ExerciseRequest request) {
        LearningSpace space = loadTutorSpace(actor, spaceId);
        ExerciseRequest req = request == null ? emptyRequest() : request;
        OffsetDateTime now = now();
        boolean publish = Boolean.TRUE.equals(req.publish());
        OnlineExercise e = OnlineExercise.builder().space(space).build();
        applySettings(e, req, false, 0, publish, now);
        e = exercises.save(e);
        saveQuestions(e, req.questions(), publish, Set.of(), Set.of());
        if (publish) {
            e.setStatus(OnlineExercise.Status.PUBLISHED);
            e.setPublishedAt(now);
            e = exercises.save(e);
            // Hẹn giờ mở: học viên chưa thấy đề nên chưa báo; tới giờ mở tác vụ nền (notifyOpened) mới báo
            if (visibleToLearner(e, now)) notifyPublished(e);
        }
        return detail(actor, spaceId, e.getExerciseId());
    }

    @Override
    @Transactional
    public ExerciseDetail update(CurrentActor actor, UUID spaceId, UUID exerciseId, ExerciseRequest request) {
        loadTutorSpace(actor, spaceId);
        OnlineExercise e = find(exerciseId, spaceId);
        ExerciseRequest req = request == null ? emptyRequest() : request;
        OffsetDateTime now = now();
        List<ExerciseAttempt> ea = attempts.findByExercise_ExerciseIdOrderByAttemptNumberAsc(exerciseId);
        boolean locked = !ea.isEmpty();
        int used = ea.stream().mapToInt(ExerciseAttempt::getAttemptNumber).max().orElse(0);
        boolean publishNow = Boolean.TRUE.equals(req.publish()) && e.getStatus() == OnlineExercise.Status.DRAFT;
        boolean wasPublished = e.getStatus() == OnlineExercise.Status.PUBLISHED;
        boolean strict = publishNow || wasPublished;
        OffsetDateTime oldCloses = e.getClosesAt();
        boolean wasVisible = visibleToLearner(e, now);
        applySettings(e, req, locked, used, strict, now);
        boolean keysChanged = false;
        if (locked) {
            // Đã có người làm: chỉ sửa được đáp án đúng, điểm, đề bài của câu có sẵn; lưu xong chấm lại các lượt đã nộp
            if (req.questions() != null && !req.questions().isEmpty()) keysChanged = updateAnswerKeys(e, req.questions());
        } else {
            // File nghe các câu cũ đang dùng: câu mới không dùng nữa thì xóa
            List<ExerciseQuestion> old = questions.findByExercise_ExerciseIdOrderByPositionAsc(exerciseId);
            Set<UUID> previousAudio = old.stream()
                    .map(this::audioOf).filter(Objects::nonNull).map(AudioInfo::audioId).collect(Collectors.toSet());
            Set<UUID> previousImages = old.stream()
                    .map(this::imageOf).filter(Objects::nonNull).map(ImageInfo::imageId).collect(Collectors.toSet());
            questions.deleteByExercise_ExerciseId(exerciseId);
            questions.flush();
            saveQuestions(e, req.questions(), strict, previousAudio, previousImages);
        }
        if (publishNow) {
            e.setStatus(OnlineExercise.Status.PUBLISHED);
            e.setPublishedAt(now);
        }
        exercises.save(e);
        if (keysChanged) regradeAll(e);
        boolean visible = visibleToLearner(e, now);
        // Học viên chỉ được báo khi đã thấy đề: vừa giao (hoặc gia sư dời giờ mở về trước) → "Có bài mới";
        // đề đang hiện mà đổi giờ đóng → báo giờ đóng mới. Đề chưa tới giờ mở thì chưa báo gì.
        if (visible && !wasVisible) notifyPublished(e);
        else if (visible && wasPublished && !sameInstant(oldCloses, e.getClosesAt())) notifyClosesChanged(e);
        return detail(actor, spaceId, exerciseId);
    }

    @Override
    @Transactional
    public void delete(CurrentActor actor, UUID spaceId, UUID exerciseId) {
        loadTutorSpace(actor, spaceId);
        OnlineExercise e = find(exerciseId, spaceId);
        if (attempts.existsByExercise_ExerciseId(exerciseId)) {
            throw ClassroomException.conflict("Học viên đã làm bài này nên không thể xóa.");
        }
        if (imageService != null && images != null) {
            imageService.deleteImages(images.findByExerciseId(exerciseId).stream().map(ExerciseImage::getImageId).toList());
        }
        boolean wasVisible = visibleToLearner(e, now());
        exercises.delete(e);
        // Học viên đã thấy đề (đã giao, đã tới giờ mở) thì báo đề đã bị gỡ, giống bài tập nộp file
        if (wasVisible) {
            notifyLearner(e, "exercise:" + exerciseId + ":deleted", "Bài làm trực tiếp đã bị gỡ",
                    tutorLabel(e) + " đã gỡ bài \"" + e.getTitle() + "\" khỏi lớp \"" + e.getSpace().getTitle()
                            + "\". Bạn không cần làm bài này nữa.");
        }
    }

    // ================================================================== học viên làm bài

    @Override
    @Transactional
    public AttemptView start(CurrentActor actor, UUID spaceId, UUID exerciseId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        requireLearnerOf(actor, space);
        OnlineExercise e = find(exerciseId, spaceId);
        OffsetDateTime now = now();
        if (!visibleToLearner(e, now)) throw notFound();
        // Khóa lớp để bấm "Bắt đầu" hai lần cùng lúc không tạo hai lượt
        spaces.lockById(space.getSpaceId());
        List<ExerciseQuestion> eq = questions.findByExercise_ExerciseIdOrderByPositionAsc(exerciseId);
        List<ExerciseAttempt> ea = attempts.findByExercise_ExerciseIdOrderByAttemptNumberAsc(exerciseId);
        ea.forEach(a -> finalizeIfDue(a, e, eq, now));
        Optional<ExerciseAttempt> inProgress = ea.stream()
                .filter(a -> a.getStatus() == ExerciseAttempt.Status.IN_PROGRESS).findFirst();
        if (inProgress.isPresent()) return toView(inProgress.get(), e, eq, false, now);

        if (classroomService.isReadOnly(space) && !openAfterCourse(space, e)) {
            throw ClassroomException.conflict(space.getStatus() == LearningSpaceStatus.COMPLETED
                    ? "Khóa học đã kết thúc nên đề không đặt giờ đóng này không còn nhận bài."
                    : "Lớp học đang ở chế độ chỉ xem nên không thể làm bài.");
        }
        if (e.getClosesAt() != null && !now.isBefore(e.getClosesAt())) {
            throw ClassroomException.conflict("Đề đã đóng nên không thể bắt đầu làm bài.");
        }
        int used = ea.stream().mapToInt(ExerciseAttempt::getAttemptNumber).max().orElse(0);
        if (used >= e.getMaxAttempts()) {
            throw ClassroomException.conflict("Bạn đã dùng hết " + e.getMaxAttempts() + " lượt làm bài này.");
        }
        if (eq.isEmpty()) throw ClassroomException.conflict("Bài tập chưa có câu hỏi.");
        ExerciseAttempt a = attempts.save(ExerciseAttempt.builder()
                .exercise(e)
                .learner(actor.learner())
                .attemptNumber(used + 1)
                .startedAt(now)
                // Có giờ đóng đề thì hạn của lượt không vượt quá giờ đóng: bắt đầu muộn sẽ còn ít thời gian hơn
                .deadlineAt(e.getTimeLimitMinutes() == null ? null : earliest(now.plusMinutes(e.getTimeLimitMinutes()), e.getClosesAt()))
                .status(ExerciseAttempt.Status.IN_PROGRESS)
                .maxScore(maxScore(eq))
                .build());
        return toView(a, e, eq, false, now);
    }

    @Override
    @Transactional
    public List<AttemptView> attempts(CurrentActor actor, UUID spaceId, UUID exerciseId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        boolean tutor = isTutorOf(actor, space);
        OnlineExercise e = find(exerciseId, spaceId);
        OffsetDateTime now = now();
        if (!tutor) {
            requireLearnerOf(actor, space);
            if (!visibleToLearner(e, now)) throw notFound();
        }
        List<ExerciseQuestion> eq = questions.findByExercise_ExerciseIdOrderByPositionAsc(exerciseId);
        List<ExerciseAttempt> ea = attempts.findByExercise_ExerciseIdOrderByAttemptNumberAsc(exerciseId);
        ea.forEach(a -> finalizeIfDue(a, e, eq, now));
        return ea.stream().map(a -> toView(a, e, eq, tutor, now)).toList();
    }

    @Override
    @Transactional
    public AttemptView attempt(CurrentActor actor, UUID spaceId, UUID exerciseId, UUID attemptId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        boolean tutor = isTutorOf(actor, space);
        if (!tutor) requireLearnerOf(actor, space);
        OnlineExercise e = find(exerciseId, spaceId);
        ExerciseAttempt a = findAttempt(attemptId, exerciseId);
        OffsetDateTime now = now();
        List<ExerciseQuestion> eq = questions.findByExercise_ExerciseIdOrderByPositionAsc(exerciseId);
        finalizeIfDue(a, e, eq, now);
        return toView(a, e, eq, tutor, now);
    }

    @Override
    @Transactional
    public void saveAnswer(CurrentActor actor, UUID spaceId, UUID exerciseId, UUID attemptId, UUID questionId,
                           JsonNode response) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        requireLearnerOf(actor, space);
        OnlineExercise e = find(exerciseId, spaceId);
        ExerciseAttempt a = findAttempt(attemptId, exerciseId);
        OffsetDateTime now = now();
        List<ExerciseQuestion> eq = questions.findByExercise_ExerciseIdOrderByPositionAsc(exerciseId);
        finalizeIfDue(a, e, eq, now);
        if (a.getStatus() != ExerciseAttempt.Status.IN_PROGRESS) {
            throw ClassroomException.conflict("Bài đã nộp nên không thể sửa đáp án.");
        }
        if (eq.stream().noneMatch(q -> q.getQuestionId().equals(questionId))) {
            throw ClassroomException.notFound("Không tìm thấy câu hỏi trong bài này.");
        }
        String json = response == null || response.isNull() ? null : engine.write(response);
        if (json != null && json.length() > RESPONSE_MAX) {
            throw ClassroomException.field("response", "Câu trả lời quá dài.");
        }
        ExerciseAnswer answer = answers.findByAttempt_AttemptIdAndQuestionId(attemptId, questionId)
                .orElseGet(() -> ExerciseAnswer.builder().attempt(a).questionId(questionId).build());
        answer.setResponse(json);
        answers.save(answer);
    }

    @Override
    @Transactional
    public AttemptView submit(CurrentActor actor, UUID spaceId, UUID exerciseId, UUID attemptId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        requireLearnerOf(actor, space);
        OnlineExercise e = find(exerciseId, spaceId);
        ExerciseAttempt a = findAttempt(attemptId, exerciseId);
        OffsetDateTime now = now();
        List<ExerciseQuestion> eq = questions.findByExercise_ExerciseIdOrderByPositionAsc(exerciseId);
        finalizeIfDue(a, e, eq, now);
        if (a.getStatus() == ExerciseAttempt.Status.IN_PROGRESS) {
            finalizeAttempt(a, e, eq, "MANUAL", now);
        }
        return toView(a, e, eq, false, now);
    }

    // ================================================================== gia sư chấm

    @Override
    @Transactional
    public AttemptView grade(CurrentActor actor, UUID spaceId, UUID exerciseId, UUID attemptId, GradeAttemptRequest request) {
        // Khóa học đã hoàn thành vẫn chấm được câu tự luận còn chờ
        classroomService.loadGradableSpace(actor, spaceId);
        OnlineExercise e = find(exerciseId, spaceId);
        ExerciseAttempt a = findAttempt(attemptId, exerciseId);
        OffsetDateTime now = now();
        List<ExerciseQuestion> eq = questions.findByExercise_ExerciseIdOrderByPositionAsc(exerciseId);
        finalizeIfDue(a, e, eq, now);
        if (a.getStatus() == ExerciseAttempt.Status.IN_PROGRESS) {
            throw ClassroomException.conflict("Học viên chưa nộp lượt làm bài này.");
        }
        OffsetDateTime regradeUntil = regradeDeadline(a);
        if (regradeUntil != null && now.isAfter(regradeUntil)) {
            throw ClassroomException.conflict("Đã quá " + AssignmentRules.REGRADE_DAYS
                    + " ngày kể từ lúc lượt làm bài có điểm nên không thể sửa điểm nữa.");
        }
        Map<UUID, ExerciseQuestion> byId = eq.stream().collect(Collectors.toMap(ExerciseQuestion::getQuestionId, q -> q));
        Map<UUID, ExerciseAnswer> existing = answers.findByAttempt_AttemptId(attemptId).stream()
                .collect(Collectors.toMap(ExerciseAnswer::getQuestionId, x -> x, (x, y) -> x));
        for (GradeItem item : request == null || request.items() == null ? List.<GradeItem>of() : request.items()) {
            ExerciseQuestion q = byId.get(item.questionId());
            if (q == null) throw ClassroomException.notFound("Không tìm thấy câu hỏi trong bài này.");
            String label = "Câu " + q.getPosition();
            if (item.score() != null && (item.score().signum() < 0 || item.score().compareTo(q.getPoints()) > 0)) {
                throw ClassroomException.field("grade", label + ": điểm phải từ 0 đến "
                        + q.getPoints().stripTrailingZeros().toPlainString() + ".");
            }
            String comment = item.comment() == null || item.comment().isBlank() ? null : item.comment().strip();
            if (comment != null && comment.length() > COMMENT_MAX) {
                throw ClassroomException.field("grade", label + ": nhận xét tối đa " + COMMENT_MAX + " ký tự.");
            }
            ExerciseAnswer ans = existing.computeIfAbsent(q.getQuestionId(),
                    id -> ExerciseAnswer.builder().attempt(a).questionId(id).correct(false).autoScore(BigDecimal.ZERO).build());
            // Câu máy đã chấm: điểm gia sư trùng điểm máy coi như không sửa (học viên không thấy "gia sư sửa điểm").
            BigDecimal score = item.score() == null ? null : item.score().setScale(2, RoundingMode.HALF_UP);
            if (score != null && !awaitsReview(q, ans)
                    && ans.getAutoScore() != null && score.compareTo(ans.getAutoScore()) == 0) {
                score = null;
            }
            ans.setTutorScore(score);
            ans.setTutorComment(comment);
            answers.save(ans);
        }
        ExerciseAttempt.Status before = a.getStatus();
        recompute(a, eq, new ArrayList<>(existing.values()));
        attempts.save(a);
        if (before == ExerciseAttempt.Status.SUBMITTED && a.getStatus() == ExerciseAttempt.Status.GRADED) {
            notifyLearner(e, "exercise-attempt:" + a.getAttemptId() + ":graded", "Bài làm trực tiếp đã được chấm",
                    "Gia sư đã chấm bài \"" + e.getTitle() + "\" lượt " + a.getAttemptNumber() + ". Vào lớp học để xem điểm và nhận xét.");
        }
        return toView(a, e, eq, true, now);
    }

    // ================================================================== chấm / tự nộp

    /**
     * Hết giờ làm bài hoặc đến giờ đóng đề (mốc nào đến trước) mà chưa nộp → tự nộp với các câu đã lưu.
     * Đóng đề luôn chặn cả lượt đang làm dở, kể cả lượt bắt đầu trước khi gia sư dời giờ đóng sớm hơn.
     */
    void finalizeIfDue(ExerciseAttempt a, OnlineExercise e, List<ExerciseQuestion> eq, OffsetDateTime now) {
        if (a.getStatus() != ExerciseAttempt.Status.IN_PROGRESS) return;
        OffsetDateTime due = earliest(a.getDeadlineAt(), e.getClosesAt());
        if (due == null || !now.isAfter(due.plusSeconds(GRACE_SECONDS))) return;
        boolean closed = e.getClosesAt() != null && !e.getClosesAt().isAfter(due);
        finalizeAttempt(a, e, eq, closed ? "CLOSED" : "TIMEOUT", due);
    }

    /** Mốc sớm hơn trong hai mốc (bỏ qua mốc null). */
    static OffsetDateTime earliest(OffsetDateTime x, OffsetDateTime y) {
        if (x == null) return y;
        if (y == null) return x;
        return x.isBefore(y) ? x : y;
    }

    /** Nộp lượt: chấm từng câu, cộng điểm; còn câu tự luận chưa có đáp án → chờ gia sư chấm. */
    void finalizeAttempt(ExerciseAttempt a, OnlineExercise e, List<ExerciseQuestion> eq, String reason, OffsetDateTime at) {
        Map<UUID, ExerciseAnswer> byQuestion = answers.findByAttempt_AttemptId(a.getAttemptId()).stream()
                .collect(Collectors.toMap(ExerciseAnswer::getQuestionId, x -> x, (x, y) -> x));
        List<ExerciseAnswer> all = new ArrayList<>();
        for (ExerciseQuestion q : eq) {
            ExerciseAnswer ans = byQuestion.getOrDefault(q.getQuestionId(),
                    ExerciseAnswer.builder().attempt(a).questionId(q.getQuestionId()).build());
            ExerciseQuestionEngine.Grade g = engine.grade(q.getType(), q.getData(), q.getPoints(), engine.read(ans.getResponse()));
            ans.setCorrect(g.correct());
            ans.setAutoScore(g.score());
            all.add(answers.save(ans));
        }
        a.setSubmittedAt(at);
        a.setSubmitReason(reason);
        a.setLate(e.getClosesAt() != null && at.isAfter(e.getClosesAt()));
        recompute(a, eq, all);
        attempts.save(a);
    }

    /**
     * Câu của lượt đã nộp đang chờ chấm (AI gợi ý, gia sư duyệt): câu luôn chấm tay (tự luận), hoặc máy không tự kết luận được
     * (correct null — điền khuyết có ô không có đáp án / điền khác đáp án).
     */
    private boolean awaitsReview(ExerciseQuestion q, ExerciseAnswer ans) {
        // Tự luận đã có kết luận lúc nộp (bỏ trống → sai, 0 điểm) thì không còn chờ gia sư
        if (q.getType() == ExerciseQuestionType.WRITTEN && ans != null && ans.getCorrect() != null) return false;
        return engine.needsManualGrading(q.getType(), q.getData())
                || (ans != null && ans.getCorrect() == null && engine.mayNeedReview(q.getType(), q.getData()));
    }

    /** Điểm lượt = tổng (điểm gia sư nếu có, ngược lại điểm máy). Còn câu chờ chấm → SUBMITTED, chưa có điểm cuối. */
    void recompute(ExerciseAttempt a, List<ExerciseQuestion> eq, List<ExerciseAnswer> all) {
        Map<UUID, ExerciseAnswer> byQuestion = all.stream()
                .collect(Collectors.toMap(ExerciseAnswer::getQuestionId, x -> x, (x, y) -> x));
        BigDecimal auto = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        boolean pending = false;
        for (ExerciseQuestion q : eq) {
            ExerciseAnswer ans = byQuestion.get(q.getQuestionId());
            BigDecimal autoScore = ans == null || ans.getAutoScore() == null ? BigDecimal.ZERO : ans.getAutoScore();
            auto = auto.add(autoScore);
            if (ans != null && ans.getTutorScore() != null) {
                total = total.add(ans.getTutorScore());
            } else if (awaitsReview(q, ans)) {
                pending = true;
            } else {
                total = total.add(autoScore);
            }
        }
        a.setAutoScore(auto.setScale(2, RoundingMode.HALF_UP));
        a.setStatus(pending ? ExerciseAttempt.Status.SUBMITTED : ExerciseAttempt.Status.GRADED);
        a.setFinalScore(pending ? null : total.setScale(2, RoundingMode.HALF_UP));
        // Mốc hạn sửa điểm: lần đầu lượt có điểm cuối. Quay lại chờ chấm (gia sư đổi đáp án) thì tính lại từ lần có điểm sau.
        if (pending) a.setGradedAt(null);
        else if (a.getGradedAt() == null) a.setGradedAt(now());
    }

    /** Hạn sửa điểm của lượt: lúc có điểm lần đầu + số ngày như bài nộp tệp; null nếu chưa có điểm. */
    static OffsetDateTime regradeDeadline(ExerciseAttempt a) {
        return a.getStatus() == ExerciseAttempt.Status.GRADED ? AssignmentRules.regradeDeadline(a.getGradedAt()) : null;
    }

    /**
     * Lớp đã hoàn thành: đề có giờ đóng vẫn làm được tới giờ đóng (giờ đóng đã qua thì "Đề đã đóng" như thường);
     * đề không đặt giờ đóng thì đóng luôn khi khóa kết thúc. Gia sư không sửa / giao đề mới ở lớp đã hoàn thành.
     */
    private static boolean openAfterCourse(LearningSpace space, OnlineExercise e) {
        return space.getStatus() == LearningSpaceStatus.COMPLETED && e.getClosesAt() != null;
    }

    // ================================================================== dựng dữ liệu trả về

    private ExerciseSummary toSummary(OnlineExercise e, List<ExerciseQuestion> eq, List<ExerciseAttempt> ea,
                                      boolean tutor, boolean readOnly, OffsetDateTime now) {
        String state = stateOf(e, now);
        Optional<ExerciseAttempt> inProgress = ea.stream()
                .filter(a -> a.getStatus() == ExerciseAttempt.Status.IN_PROGRESS).findFirst();
        int used = ea.stream().mapToInt(ExerciseAttempt::getAttemptNumber).max().orElse(0);
        BigDecimal best = ea.stream().filter(a -> a.getStatus() == ExerciseAttempt.Status.GRADED && a.getFinalScore() != null)
                .map(ExerciseAttempt::getFinalScore).max(Comparator.naturalOrder()).orElse(null);
        boolean pending = ea.stream().anyMatch(a -> a.getStatus() == ExerciseAttempt.Status.SUBMITTED);
        boolean canStart = !tutor && !readOnly && "OPEN".equals(state)
                && (inProgress.isPresent() || used < e.getMaxAttempts()) && !eq.isEmpty();
        if (!tutor && inProgress.isPresent()) canStart = true;
        return new ExerciseSummary(e.getExerciseId(), e.getTitle(), e.getStatus().name(), state,
                e.getOpensAt(), e.getClosesAt(), e.getTimeLimitMinutes(), e.getMaxAttempts(), e.getGradingMode().name(),
                e.isShowAnswers(), eq.size(), maxScore(eq), used, inProgress.map(ExerciseAttempt::getAttemptId).orElse(null),
                best, pending, canStart, !ea.isEmpty(), tutor && !readOnly, e.getCreatedAt());
    }

    private AttemptView toView(ExerciseAttempt a, OnlineExercise e, List<ExerciseQuestion> eq, boolean forTutor,
                               OffsetDateTime now) {
        boolean inProgress = a.getStatus() == ExerciseAttempt.Status.IN_PROGRESS;
        // Học viên chỉ thấy đáp án khi không còn làm lại được (hết lượt hoặc đề đã đóng) – tránh xem đáp án rồi làm lượt sau
        boolean released = forTutor || (!inProgress && e.isShowAnswers() && answersReleased(e, a, now));
        boolean answersVisible = !inProgress && released;
        boolean answersLater = !forTutor && !inProgress && e.isShowAnswers() && !released;
        Map<UUID, ExerciseAnswer> byQuestion = answers.findByAttempt_AttemptId(a.getAttemptId()).stream()
                .collect(Collectors.toMap(ExerciseAnswer::getQuestionId, x -> x, (x, y) -> x));
        List<AttemptQuestion> items = eq.stream().map(q -> {
            ExerciseAnswer ans = byQuestion.get(q.getQuestionId());
            boolean manual = inProgress ? engine.needsManualGrading(q.getType(), q.getData()) : awaitsReview(q, ans);
            JsonNode response = ans == null || ans.getResponse() == null ? null : engine.read(ans.getResponse());
            Boolean correct = null;
            BigDecimal score = null;
            BigDecimal autoScore = null;
            String comment = null;
            if (!inProgress) {
                correct = ans == null ? (manual ? null : Boolean.FALSE) : ans.getCorrect();
                autoScore = ans == null ? BigDecimal.ZERO : ans.getAutoScore();
                if (ans != null && ans.getTutorScore() != null) score = ans.getTutorScore();
                else if (!manual) score = autoScore == null ? BigDecimal.ZERO : autoScore;
                comment = ans == null ? null : ans.getTutorComment();
            }
            return new AttemptQuestion(q.getQuestionId(), q.getPosition(), q.getType(), q.getPrompt(), q.getPoints(),
                    engine.learnerView(q.getType(), q.getData(), seed(a, q)), response, correct, score, autoScore,
                    manual, comment, answersVisible ? engine.correctAnswer(q.getType(), q.getData()) : null, audioOf(q),
                    imageOf(q));
        }).toList();
        // Lượt có giới hạn thời gian: đồng hồ đếm tới mốc sớm hơn giữa hết giờ và giờ đóng đề
        OffsetDateTime attemptDue = a.getDeadlineAt() == null ? null : earliest(a.getDeadlineAt(), e.getClosesAt());
        Long remaining = inProgress && attemptDue != null
                ? Math.max(0, Duration.between(now, attemptDue).getSeconds()) : null;
        User learnerUser = a.getLearner() == null ? null : a.getLearner().getUser();
        return new AttemptView(a.getAttemptId(), e.getExerciseId(), e.getTitle(), e.getInstructions(),
                a.getAttemptNumber(), e.getMaxAttempts(), a.getStatus().name(),
                a.getStartedAt(), attemptDue, e.getClosesAt(), a.getSubmittedAt(), now, remaining,
                a.getSubmitReason(), a.isLate(), inProgress ? null : a.getAutoScore(), a.getFinalScore(), a.getMaxScore(),
                answersVisible, answersLater, learnerUser == null ? null : learnerUser.getFullName(), items,
                regradeDeadline(a));
    }

    /**
     * Đáp án đúng được mở cho học viên khi họ không còn làm lại được: đề đã đóng, hoặc đã dùng hết số lượt
     * và không còn lượt nào đang làm dở (đang làm lượt cuối thì chưa xem được đáp án các lượt trước).
     */
    private boolean answersReleased(OnlineExercise e, ExerciseAttempt a, OffsetDateTime now) {
        if (e.getClosesAt() != null && !now.isBefore(e.getClosesAt())) return true;
        UUID learnerId = a.getLearner() == null ? null : a.getLearner().getLearnerId();
        List<ExerciseAttempt> mine = attempts.findByExercise_ExerciseIdOrderByAttemptNumberAsc(e.getExerciseId()).stream()
                .filter(x -> x.getLearner() == null || learnerId == null || learnerId.equals(x.getLearner().getLearnerId()))
                .toList();
        boolean active = mine.stream().anyMatch(x -> x.getStatus() == ExerciseAttempt.Status.IN_PROGRESS);
        int used = mine.stream().mapToInt(ExerciseAttempt::getAttemptNumber).max().orElse(a.getAttemptNumber());
        return !active && used >= e.getMaxAttempts();
    }

    // ================================================================== kiểm tra dữ liệu bài

    private void applySettings(OnlineExercise e, ExerciseRequest req, boolean locked, int usedAttempts, boolean strict,
                               OffsetDateTime now) {
        String title = req.title() == null ? "" : req.title().strip();
        if (title.isEmpty()) throw ClassroomException.field("title", "Vui lòng nhập tiêu đề bài tập.");
        if (title.length() > TITLE_MAX) throw ClassroomException.field("title", "Tiêu đề bài tập tối đa " + TITLE_MAX + " ký tự.");
        String instructions = req.instructions() == null || req.instructions().isBlank() ? null : req.instructions().strip();
        if (instructions != null && instructions.length() > INSTRUCTIONS_MAX) {
            throw ClassroomException.field("instructions", "Hướng dẫn làm bài tối đa " + INSTRUCTIONS_MAX + " ký tự.");
        }
        if (req.opensAt() != null && req.closesAt() != null && !req.opensAt().isBefore(req.closesAt())) {
            throw ClassroomException.field("closesAt", "Thời gian đóng đề phải sau thời gian mở đề.");
        }
        boolean closesChanged = !sameInstant(req.closesAt(), e.getClosesAt());
        if (strict && closesChanged && req.closesAt() != null && !req.closesAt().isAfter(now)) {
            throw ClassroomException.field("closesAt", "Thời gian đóng đề phải ở tương lai.");
        }
        // Giờ mở / đóng đề không được sau ngày kết thúc khóa; chỉ kiểm tra giá trị vừa đổi (khóa bị kéo kết thúc sớm sau khi giao
        // thì đề cũ vẫn sửa được phần khác)
        boolean opensChanged = !sameInstant(req.opensAt(), e.getOpensAt());
        if ((opensChanged && req.opensAt() != null) || (closesChanged && req.closesAt() != null)) {
            java.time.LocalDate end = classroomService.courseEndDate(e.getSpace());
            if (end != null) {
                String date = AssignmentRules.courseEndLabel(end);
                if (opensChanged && AssignmentRules.afterCourseEnd(req.opensAt(), end)) {
                    throw ClassroomException.field("opensAt", "Thời gian mở đề không được sau ngày kết thúc khóa học (" + date + ").");
                }
                if (closesChanged && AssignmentRules.afterCourseEnd(req.closesAt(), end)) {
                    throw ClassroomException.field("closesAt", "Thời gian đóng đề không được sau ngày kết thúc khóa học (" + date + ").");
                }
            }
        }
        int maxAttempts = req.maxAttempts() == null ? 1 : req.maxAttempts();
        if (maxAttempts < 1 || maxAttempts > MAX_ATTEMPTS) {
            throw ClassroomException.field("maxAttempts", "Số lượt làm bài phải từ 1 đến " + MAX_ATTEMPTS + ".");
        }
        if (maxAttempts < usedAttempts) {
            throw ClassroomException.field("maxAttempts", "Học viên đã làm " + usedAttempts
                    + " lượt nên số lượt làm bài phải từ " + usedAttempts + " trở lên.");
        }
        e.setTitle(title);
        e.setInstructions(instructions);
        e.setOpensAt(req.opensAt());
        e.setClosesAt(req.closesAt());
        e.setMaxAttempts(maxAttempts);
        e.setShowAnswers(req.showAnswers() == null || req.showAnswers());
        if (locked) return; // đã có người làm: giữ nguyên thời gian làm bài và cách chấm
        Integer limit = req.timeLimitMinutes();
        if (limit != null && (limit < 1 || limit > MAX_TIME_LIMIT)) {
            throw ClassroomException.field("timeLimitMinutes", "Thời gian làm bài phải từ 1 đến " + MAX_TIME_LIMIT + " phút, hoặc để trống nếu không giới hạn.");
        }
        e.setTimeLimitMinutes(limit);
        // Cách chấm không lấy từ request: suy ra từ các câu hỏi trong saveQuestions
    }

    private void saveQuestions(OnlineExercise e, List<QuestionInput> inputs, boolean strict, Set<UUID> previousAudio,
                               Set<UUID> previousImages) {
        List<QuestionInput> list = inputs == null ? List.of() : inputs;
        if (list.size() > MAX_QUESTIONS) {
            throw ClassroomException.field(ExerciseQuestionEngine.FIELD, "Mỗi bài có tối đa " + MAX_QUESTIONS + " câu hỏi.");
        }
        if (strict && list.isEmpty()) {
            throw ClassroomException.field(ExerciseQuestionEngine.FIELD, "Bài tập cần có ít nhất một câu hỏi.");
        }
        boolean auto = e.getGradingMode() == OnlineExercise.GradingMode.AUTO;
        Map<UUID, ExerciseAudio> audioById = loadAudios(e, list);
        Map<UUID, ExerciseImage> imageById = loadImages(e, list);
        List<ExerciseQuestion> rows = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            QuestionInput in = list.get(i);
            String label = "Câu " + (i + 1);
            BigDecimal points = in.points() == null && !strict ? BigDecimal.ONE : in.points();
            String data = engine.validate(in.type(), in.prompt(), points, in.data(), strict, auto, label);
            data = attachAudio(data, in, in.audioId() == null ? null : audioById.get(in.audioId()), label, strict);
            data = attachImage(data, in.imageId() == null ? null : imageById.get(in.imageId()));
            rows.add(ExerciseQuestion.builder()
                    .exercise(e)
                    .position(i + 1)
                    .type(in.type())
                    .prompt(in.prompt() == null || in.prompt().isBlank() ? null : in.prompt().strip())
                    .data(data)
                    .points(points.setScale(2, RoundingMode.HALF_UP))
                    .build());
        }
        questions.saveAll(rows);
        syncAudios(e, audioById.values(), previousAudio);
        syncImages(e, imageById.values(), previousImages);
        // Cách chấm của bài suy ra từ từng câu: có câu tự luận gia sư chấm → "Gia sư chấm", ngược lại "Hệ thống chấm tự động"
        boolean manual = rows.stream().anyMatch(r -> engine.mayNeedReview(r.getType(), r.getData()));
        e.setGradingMode(manual ? OnlineExercise.GradingMode.TUTOR : OnlineExercise.GradingMode.AUTO);
    }

    // ================================================================== file nghe của câu hỏi

    static final int MAX_PLAYS = 5;

    /** File nghe các câu đang dùng: phải thuộc lớp này và chưa gắn vào bài khác. */
    private Map<UUID, ExerciseAudio> loadAudios(OnlineExercise e, List<QuestionInput> list) {
        List<UUID> ids = list.stream().map(QuestionInput::audioId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        if (audios == null) throw ClassroomException.field(ExerciseQuestionEngine.FIELD, "Không tìm thấy file nghe.");
        Map<UUID, ExerciseAudio> found = audios.findByAudioIdInAndSpaceId(ids, e.getSpace().getSpaceId()).stream()
                .filter(a -> a.getExerciseId() == null || a.getExerciseId().equals(e.getExerciseId()))
                .collect(Collectors.toMap(ExerciseAudio::getAudioId, a -> a));
        for (int i = 0; i < list.size(); i++) {
            UUID id = list.get(i).audioId();
            if (id != null && !found.containsKey(id)) {
                throw ClassroomException.field(ExerciseQuestionEngine.FIELD,
                        "Câu " + (i + 1) + ": không tìm thấy file nghe. Vui lòng tải lại file.");
            }
        }
        return found;
    }

    /**
     * Câu nghe: ghi mã file nghe + số lần nghe tối đa vào dữ liệu câu (khóa "audio");
     * câu đánh dấu "Câu nghe" nhưng chưa có file → khóa "listening" (giữ số lần nghe), không giao bài được.
     */
    private String attachAudio(String data, QuestionInput in, ExerciseAudio audio, String label, boolean strict) {
        if (!in.isListening()) return data;
        Integer plays = in.maxPlays();
        if (plays != null && (plays < 1 || plays > MAX_PLAYS)) {
            throw ClassroomException.field(ExerciseQuestionEngine.FIELD,
                    label + ": số lần nghe tối đa phải từ 1 đến " + MAX_PLAYS + ", hoặc không giới hạn.");
        }
        com.fasterxml.jackson.databind.node.ObjectNode node = (com.fasterxml.jackson.databind.node.ObjectNode) engine.read(data);
        if (in.audioId() == null) {
            if (strict) {
                throw ClassroomException.field(ExerciseQuestionEngine.FIELD,
                        label + ": là câu nghe nhưng chưa có file nghe. Hãy thêm file nghe trước khi giao bài.");
            }
            com.fasterxml.jackson.databind.node.ObjectNode l = node.putObject("listening");
            if (plays != null) l.put("maxPlays", plays);
            return engine.write(node);
        }
        com.fasterxml.jackson.databind.node.ObjectNode a = node.putObject("audio");
        a.put("id", audio.getAudioId().toString());
        a.put("fileName", audio.getFileName());
        a.put("fileSize", audio.getFileSize());
        if (plays != null) a.put("maxPlays", plays);
        return engine.write(node);
    }

    /**
     * Gắn file đang dùng vào bài; file các câu cũ không còn câu nào dùng thì gỡ khỏi bài (exercise_id = NULL)
     * để ExerciseAudioService dọn sau (xóa cả trên Cloudflare R2). Bài không có file nghe thì không đụng tới bảng exercise_audio.
     */
    private void syncAudios(OnlineExercise e, Collection<ExerciseAudio> used, Set<UUID> previousAudio) {
        if (audios == null) return;
        Set<UUID> usedIds = used.stream().map(ExerciseAudio::getAudioId).collect(Collectors.toSet());
        List<ExerciseAudio> link = used.stream().filter(a -> a.getExerciseId() == null).toList();
        link.forEach(a -> a.setExerciseId(e.getExerciseId()));
        if (!link.isEmpty()) audios.saveAll(link);
        List<UUID> stale = previousAudio.stream().filter(id -> !usedIds.contains(id)).toList();
        if (stale.isEmpty()) return;
        List<ExerciseAudio> unlink = audios.findAllById(stale);
        unlink.forEach(a -> a.setExerciseId(null));
        audios.saveAll(unlink);
    }

    /** File nghe của câu (null = không có). */
    private AudioInfo audioOf(ExerciseQuestion q) {
        JsonNode a = engine.read(q.getData()).get("audio");
        if (a == null || !a.isObject() || !a.hasNonNull("id")) return null;
        try {
            return new AudioInfo(UUID.fromString(a.get("id").asText()), a.path("fileName").asText("file-nghe.mp3"),
                    a.path("fileSize").asLong(0), a.hasNonNull("maxPlays") ? a.get("maxPlays").asInt() : null);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** Câu nghe (có hoặc chưa có file); null = câu thường. */
    private ListeningInfo listeningOf(ExerciseQuestion q) {
        AudioInfo audio = audioOf(q);
        if (audio != null) return new ListeningInfo(true, audio.maxPlays());
        JsonNode l = engine.read(q.getData()).get("listening");
        if (l == null || !l.isObject()) return null;
        return new ListeningInfo(true, l.hasNonNull("maxPlays") ? l.get("maxPlays").asInt() : null);
    }

    /** Dữ liệu câu cho gia sư soạn: bỏ khóa "audio" / "listening" / "image" (đã trả riêng trong các trường tương ứng). */
    private static JsonNode withoutAudio(JsonNode data) {
        if (data instanceof com.fasterxml.jackson.databind.node.ObjectNode o
                && (o.has("audio") || o.has("listening") || o.has("image"))) {
            com.fasterxml.jackson.databind.node.ObjectNode copy = o.deepCopy();
            copy.remove("audio");
            copy.remove("listening");
            copy.remove("image");
            return copy;
        }
        return data;
    }

    // ================================================================== ảnh minh họa của câu hỏi

    /** Ảnh các câu đang dùng: phải thuộc lớp này và chưa gắn vào bài khác. */
    private Map<UUID, ExerciseImage> loadImages(OnlineExercise e, List<QuestionInput> list) {
        List<UUID> ids = list.stream().map(QuestionInput::imageId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        if (images == null) throw ClassroomException.field(ExerciseQuestionEngine.FIELD, "Không tìm thấy ảnh.");
        Map<UUID, ExerciseImage> found = images.findByImageIdInAndSpaceId(ids, e.getSpace().getSpaceId()).stream()
                .filter(i -> i.getExerciseId() == null || i.getExerciseId().equals(e.getExerciseId()))
                .collect(Collectors.toMap(ExerciseImage::getImageId, i -> i));
        for (int i = 0; i < list.size(); i++) {
            UUID id = list.get(i).imageId();
            if (id != null && !found.containsKey(id)) {
                throw ClassroomException.field(ExerciseQuestionEngine.FIELD,
                        "Câu " + (i + 1) + ": không tìm thấy ảnh. Vui lòng tải lại ảnh.");
            }
        }
        return found;
    }

    /** Ghi mã ảnh vào dữ liệu câu (khóa "image"). */
    private String attachImage(String data, ExerciseImage image) {
        if (image == null) return data;
        com.fasterxml.jackson.databind.node.ObjectNode node = (com.fasterxml.jackson.databind.node.ObjectNode) engine.read(data);
        com.fasterxml.jackson.databind.node.ObjectNode i = node.putObject("image");
        i.put("id", image.getImageId().toString());
        i.put("fileName", image.getFileName());
        i.put("fileSize", image.getFileSize());
        return engine.write(node);
    }

    /** Gắn ảnh đang dùng vào bài; ảnh các câu cũ không còn dùng thì xóa luôn (cả trên R2). */
    private void syncImages(OnlineExercise e, Collection<ExerciseImage> used, Set<UUID> previousImages) {
        if (images == null) return;
        Set<UUID> usedIds = used.stream().map(ExerciseImage::getImageId).collect(Collectors.toSet());
        List<ExerciseImage> link = used.stream().filter(i -> i.getExerciseId() == null).toList();
        link.forEach(i -> i.setExerciseId(e.getExerciseId()));
        if (!link.isEmpty()) images.saveAll(link);
        List<UUID> stale = previousImages.stream().filter(id -> !usedIds.contains(id)).toList();
        if (stale.isEmpty()) return;
        if (imageService != null) {
            // Chỉ xóa ảnh đang gắn với chính bài này (không đụng ảnh của bài khác dù cùng lớp)
            imageService.deleteImages(images.findAllById(stale).stream()
                    .filter(i -> Objects.equals(i.getExerciseId(), e.getExerciseId()))
                    .map(ExerciseImage::getImageId).toList());
            return;
        }
        List<ExerciseImage> unlink = images.findAllById(stale);
        unlink.forEach(i -> i.setExerciseId(null));
        images.saveAll(unlink);
    }

    /** Ảnh của câu (null = không có). */
    private ImageInfo imageOf(ExerciseQuestion q) {
        JsonNode i = engine.read(q.getData()).get("image");
        if (i == null || !i.isObject() || !i.hasNonNull("id")) return null;
        try {
            return new ImageInfo(UUID.fromString(i.get("id").asText()), i.path("fileName").asText("anh"),
                    i.path("fileSize").asLong(0));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    // ================================================================== hỗ trợ

    private LearningSpace loadTutorSpace(CurrentActor actor, UUID spaceId) {
        if (!actor.isTutor()) throw ClassroomException.forbidden("Chỉ gia sư của lớp mới được soạn và chấm bài làm trực tiếp.");
        return classroomService.loadManageableSpace(actor, spaceId);
    }

    private static void requireLearnerOf(CurrentActor actor, LearningSpace space) {
        if (!actor.isLearner() || !Objects.equals(actor.learner().getLearnerId(), space.getLearner().getLearnerId())) {
            throw ClassroomException.forbidden("Chỉ học viên của lớp mới được làm bài.");
        }
    }

    private static boolean isTutorOf(CurrentActor actor, LearningSpace space) {
        return actor.isTutor() && Objects.equals(actor.tutor().getTutorId(), space.getTutor().getTutorId());
    }

    private OnlineExercise find(UUID exerciseId, UUID spaceId) {
        return exercises.findByExerciseIdAndSpace_SpaceId(exerciseId, spaceId).orElseThrow(OnlineExerciseServiceImpl::notFound);
    }

    private ExerciseAttempt findAttempt(UUID attemptId, UUID exerciseId) {
        return attempts.findByAttemptIdAndExercise_ExerciseId(attemptId, exerciseId)
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy lượt làm bài."));
    }

    private static ClassroomException notFound() {
        return ClassroomException.notFound("Không tìm thấy bài tập trong lớp học này.");
    }

    static boolean visibleToLearner(OnlineExercise e, OffsetDateTime now) {
        return e.getStatus() == OnlineExercise.Status.PUBLISHED && (e.getOpensAt() == null || !now.isBefore(e.getOpensAt()));
    }

    static String stateOf(OnlineExercise e, OffsetDateTime now) {
        if (e.getStatus() == OnlineExercise.Status.DRAFT) return "DRAFT";
        if (e.getOpensAt() != null && now.isBefore(e.getOpensAt())) return "NOT_OPEN";
        if (e.getClosesAt() != null && !now.isBefore(e.getClosesAt())) return "CLOSED";
        return "OPEN";
    }

    private static BigDecimal maxScore(List<ExerciseQuestion> eq) {
        return eq.stream().map(ExerciseQuestion::getPoints).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private static List<ExerciseQuestion> sorted(List<ExerciseQuestion> eq) {
        return eq.stream().sorted(Comparator.comparing(ExerciseQuestion::getPosition)).toList();
    }

    private static long seed(ExerciseAttempt a, ExerciseQuestion q) {
        return a.getAttemptId().getMostSignificantBits() ^ q.getQuestionId().getLeastSignificantBits();
    }

    private static boolean sameInstant(OffsetDateTime a, OffsetDateTime b) {
        if (a == null || b == null) return a == b;
        return a.isEqual(b);
    }

    private static ExerciseRequest emptyRequest() {
        return new ExerciseRequest(null, null, null, null, null, null, null, null, false, List.of());
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    // ================================================================== sửa đáp án khi đã có người làm + chấm lại

    /** Khóa đáp án của từng dạng câu: được sửa khi đã có người làm; mọi phần khác của câu phải giữ nguyên. */
    private static final Map<ExerciseQuestionType, Set<String>> KEY_FIELDS = Map.of(
            ExerciseQuestionType.SINGLE_CHOICE, Set.of("correct"),
            ExerciseQuestionType.MULTI_CHOICE, Set.of("correct"),
            ExerciseQuestionType.TRUE_FALSE, Set.of("correct"),
            ExerciseQuestionType.WORD_BANK, Set.of("correct"),
            ExerciseQuestionType.FILL_BLANK, Set.of("answers"),
            ExerciseQuestionType.WRITTEN, Set.of("accepted"));
    /** Phần gắn file nghe / ảnh: giữ như cũ (đã có người làm thì không đổi file). */
    private static final Set<String> MEDIA_FIELDS = Set.of("audio", "listening", "image");

    /**
     * Đề đã có người làm: chỉ cho sửa đáp án đúng, điểm và đề bài của các câu có sẵn (không thêm / xóa / đổi dạng câu,
     * không đổi lựa chọn, chỗ trống, cặp nối, mục sắp xếp – câu trả lời đã lưu theo vị trí). Trả về true nếu có câu thay đổi.
     */
    private boolean updateAnswerKeys(OnlineExercise e, List<QuestionInput> inputs) {
        List<ExerciseQuestion> old = sorted(questions.findByExercise_ExerciseIdOrderByPositionAsc(e.getExerciseId()));
        if (inputs.size() != old.size()) {
            throw ClassroomException.field(ExerciseQuestionEngine.FIELD,
                    "Học viên đã làm bài nên không thêm hoặc xóa câu hỏi được.");
        }
        boolean auto = e.getGradingMode() == OnlineExercise.GradingMode.AUTO;
        boolean changed = false;
        for (int i = 0; i < old.size(); i++) {
            ExerciseQuestion q = old.get(i);
            QuestionInput in = inputs.get(i);
            String label = "Câu " + (i + 1);
            if (in.type() != q.getType()) {
                throw ClassroomException.field(ExerciseQuestionEngine.FIELD,
                        label + ": học viên đã làm bài nên không đổi dạng câu được.");
            }
            String data = engine.validate(in.type(), in.prompt(), in.points(), in.data(), true, auto, label);
            data = keepMedia(data, q.getData());
            if (!structureOf(q.getType(), data).equals(structureOf(q.getType(), q.getData()))) {
                throw ClassroomException.field(ExerciseQuestionEngine.FIELD, label + ": học viên đã làm bài nên chỉ sửa được "
                        + "đáp án đúng, điểm và đề bài; không thêm / bớt / đổi lựa chọn, chỗ trống, cặp nối hay thứ tự mục.");
            }
            String prompt = in.prompt() == null || in.prompt().isBlank() ? null : in.prompt().strip();
            BigDecimal points = in.points().setScale(2, RoundingMode.HALF_UP);
            if (!Objects.equals(data, q.getData()) || !Objects.equals(prompt, q.getPrompt())
                    || points.compareTo(q.getPoints()) != 0) {
                q.setData(data);
                q.setPrompt(prompt);
                q.setPoints(points);
                questions.save(q); // cập nhật câu có sẵn (giữ mã câu: câu trả lời đã lưu gắn theo mã câu)
                changed = true;
            }
        }
        return changed;
    }

    /** Dữ liệu câu bỏ phần đáp án và phần file: hai câu cùng "khung" thì học viên thấy giống nhau. */
    private JsonNode structureOf(ExerciseQuestionType type, String data) {
        com.fasterxml.jackson.databind.node.ObjectNode node = engine.read(data).deepCopy();
        boolean legacyBank = type == ExerciseQuestionType.WORD_BANK && !node.has("options");
        if (!legacyBank) KEY_FIELDS.getOrDefault(type, Set.of()).forEach(node::remove);
        MEDIA_FIELDS.forEach(node::remove);
        return node;
    }

    private String keepMedia(String data, String oldData) {
        com.fasterxml.jackson.databind.node.ObjectNode node = (com.fasterxml.jackson.databind.node.ObjectNode) engine.read(data);
        JsonNode old = engine.read(oldData);
        for (String f : MEDIA_FIELDS) if (old.has(f)) node.set(f, old.get(f));
        return engine.write(node);
    }

    /**
     * Chấm lại mọi lượt đã nộp theo đáp án / điểm mới: câu máy chấm được chấm lại, điểm gia sư đã cho thì giữ
     * (cắt bớt nếu vượt điểm mới của câu). Học viên có điểm lượt thay đổi nhận thông báo.
     */
    private void regradeAll(OnlineExercise e) {
        List<ExerciseQuestion> eq = sorted(questions.findByExercise_ExerciseIdOrderByPositionAsc(e.getExerciseId()));
        BigDecimal max = maxScore(eq);
        for (ExerciseAttempt a : attempts.findByExercise_ExerciseIdOrderByAttemptNumberAsc(e.getExerciseId())) {
            if (a.getStatus() == ExerciseAttempt.Status.IN_PROGRESS) {
                a.setMaxScore(max); // lượt đang làm sẽ được chấm theo đáp án mới khi nộp
                attempts.save(a);
                continue;
            }
            BigDecimal before = a.getFinalScore();
            ExerciseAttempt.Status statusBefore = a.getStatus();
            Map<UUID, ExerciseAnswer> byQuestion = answers.findByAttempt_AttemptId(a.getAttemptId()).stream()
                    .collect(Collectors.toMap(ExerciseAnswer::getQuestionId, x -> x, (x, y) -> x));
            List<ExerciseAnswer> all = new ArrayList<>();
            for (ExerciseQuestion q : eq) {
                ExerciseAnswer ans = byQuestion.getOrDefault(q.getQuestionId(),
                        ExerciseAnswer.builder().attempt(a).questionId(q.getQuestionId()).build());
                ExerciseQuestionEngine.Grade g = engine.grade(q.getType(), q.getData(), q.getPoints(), engine.read(ans.getResponse()));
                ans.setCorrect(g.correct());
                ans.setAutoScore(g.score());
                if (ans.getTutorScore() != null && ans.getTutorScore().compareTo(q.getPoints()) > 0) ans.setTutorScore(q.getPoints());
                all.add(answers.save(ans));
            }
            a.setMaxScore(max);
            recompute(a, eq, all);
            attempts.save(a);
            boolean scoreChanged = a.getStatus() == ExerciseAttempt.Status.GRADED
                    && (statusBefore != ExerciseAttempt.Status.GRADED || before == null || before.compareTo(a.getFinalScore()) != 0);
            if (scoreChanged) {
                notifyLearner(e, "exercise-attempt:" + a.getAttemptId() + ":regraded:" + plain(a.getFinalScore()) + "/" + plain(max),
                        "Bài làm trực tiếp được chấm lại",
                        "Gia sư đã sửa đáp án bài \"" + e.getTitle() + "\". Lượt " + a.getAttemptNumber() + ": "
                                + (before == null ? "" : plain(before) + " → ") + plain(a.getFinalScore()) + "/" + plain(max) + " điểm.");
            }
        }
    }

    // ================================================================== thông báo cho học viên (FE-12)

    /** Xóa hẳn ảnh bị bỏ / ảnh của bài bị xóa (cả trên R2). Không bắt buộc: test dựng service bằng tay vẫn chạy. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.progress.service.ExerciseImageService imageService;

    public void setImageService(com.kizuna.features.progress.service.ExerciseImageService imageService) {
        this.imageService = imageService;
    }

    /** Không bắt buộc: test dựng service bằng tay vẫn chạy khi không có module thông báo. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.notification.service.NotificationEvents notificationEvents;

    public void setNotificationEvents(com.kizuna.features.notification.service.NotificationEvents notificationEvents) {
        this.notificationEvents = notificationEvents;
    }

    @Override
    @Transactional
    public int notifyOpened() {
        OffsetDateTime now = now();
        List<OnlineExercise> opened = exercises.findOpenedWithoutNotice(now, now.minusDays(OPEN_NOTICE_DAYS));
        opened.forEach(this::notifyPublished);
        return opened.size();
    }

    /** Tới giờ mở mà máy chủ tắt quá chừng này ngày thì thôi không báo đề cũ nữa. */
    static final int OPEN_NOTICE_DAYS = 7;

    /** Báo lúc học viên đã thấy đề (đã giao, đã tới giờ mở) nên chỉ ghi giờ đóng; mã sự kiện cố định theo đề. */
    private void notifyPublished(OnlineExercise e) {
        String when = e.getClosesAt() == null ? "" : ", đóng lúc " + vnTime(e.getClosesAt());
        notifyLearner(e, "exercise:" + e.getExerciseId() + ":published", "Có bài làm trực tiếp mới",
                tutorLabel(e) + " vừa giao bài làm trực tiếp \"" + e.getTitle() + "\" trong lớp \""
                        + e.getSpace().getTitle() + "\"" + when + ".");
    }

    private void notifyClosesChanged(OnlineExercise e) {
        String key = "exercise:" + e.getExerciseId() + ":closes:" + (e.getClosesAt() == null ? "none" : e.getClosesAt().toInstant());
        notifyLearner(e, key, "Bài làm trực tiếp đổi giờ đóng",
                "Bài \"" + e.getTitle() + "\" " + (e.getClosesAt() == null ? "không còn giờ đóng đề." : "đổi giờ đóng đề thành " + vnTime(e.getClosesAt()) + "."));
    }

    private void notifyLearner(OnlineExercise e, String key, String title, String content) {
        if (notificationEvents == null || e.getSpace() == null || e.getSpace().getLearner() == null
                || e.getSpace().getLearner().getUser() == null) return;
        notificationEvents.publish(key, "ASSIGNMENT", title, content, "/learner/my-courses",
                List.of(e.getSpace().getLearner().getUser().getUserId()));
    }

    private static String tutorLabel(OnlineExercise e) {
        User user = e.getSpace() == null || e.getSpace().getTutor() == null ? null : e.getSpace().getTutor().getUser();
        return user == null || user.getFullName() == null || user.getFullName().isBlank() ? "Gia sư" : "Gia sư " + user.getFullName();
    }

    private static String vnTime(OffsetDateTime time) {
        return time.atZoneSameInstant(VN).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy"));
    }

    private static String plain(BigDecimal value) {
        return value == null ? "0" : value.stripTrailingZeros().toPlainString();
    }
}
