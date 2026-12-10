package com.kizuna.features.progress.service.impl;

import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.classroom.util.MaterialFileValidator;
import com.kizuna.features.classroom.util.MaterialFileValidator.MaterialFileType;
import com.kizuna.features.progress.dto.GradeRequest;
import com.kizuna.features.progress.dto.SubmissionFileContent;
import com.kizuna.features.progress.dto.SubmissionResponse;
import com.kizuna.features.progress.entity.Assignment;
import com.kizuna.features.progress.entity.AssignmentSubmission;
import com.kizuna.features.progress.entity.AssignmentSubmissionStatus;
import com.kizuna.features.progress.entity.SubmissionFile;
import com.kizuna.features.progress.mapper.AssignmentMapper;
import com.kizuna.features.progress.repository.AssignmentRepository;
import com.kizuna.features.progress.repository.AssignmentSubmissionRepository;
import com.kizuna.features.progress.repository.SubmissionFileRepository;
import com.kizuna.features.progress.service.SubmissionService;
import com.kizuna.features.progress.util.AssignmentRules;
import com.kizuna.features.progress.util.SubmissionFileSupport;
import com.kizuna.features.storage.R2FileStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Nộp bài / sửa bài đã nộp / chấm điểm theo quy tắc trong {@link AssignmentRules}.
 * Mỗi học viên một bài nộp cho mỗi bài tập; bản ghi và nội dung tệp được ghi trong cùng một giao dịch.
 */
@Service
public class SubmissionServiceImpl implements SubmissionService {

    static final int CONTENT_MAX = 5000;
    static final int FEEDBACK_MAX = 5000;

    private final ClassroomService classroomService;
    private final AssignmentRepository assignmentRepository;
    private final AssignmentSubmissionRepository submissionRepository;
    private final SubmissionFileRepository fileRepository;
    private final MaterialFileValidator fileValidator;
    private final Clock clock;

    /** FE-12 (thêm 2026-11-10): thông báo tự động trong ứng dụng. Không bắt buộc, nên test dựng service bằng tay vẫn chạy. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.notification.service.NotificationEvents notificationEvents;

    /** Nội dung tệp bài làm trên R2 khi bật; test dựng bằng tay thì giữ lưu DB. */
    @Autowired(required = false)
    private R2FileStore r2 = R2FileStore.disabled();

    static String r2Key(UUID fileId) {
        return "submissions/" + fileId;
    }

    @Autowired
    public SubmissionServiceImpl(ClassroomService classroomService, AssignmentRepository assignmentRepository,
                                 AssignmentSubmissionRepository submissionRepository,
                                 SubmissionFileRepository fileRepository, MaterialFileValidator fileValidator) {
        this(classroomService, assignmentRepository, submissionRepository, fileRepository, fileValidator,
                Clock.systemDefaultZone());
    }

    public SubmissionServiceImpl(ClassroomService classroomService, AssignmentRepository assignmentRepository,
                                 AssignmentSubmissionRepository submissionRepository,
                                 SubmissionFileRepository fileRepository, MaterialFileValidator fileValidator,
                                 Clock clock) {
        this.classroomService = classroomService;
        this.assignmentRepository = assignmentRepository;
        this.submissionRepository = submissionRepository;
        this.fileRepository = fileRepository;
        this.fileValidator = fileValidator;
        this.clock = clock;
    }

    @Override
    @Transactional
    public SubmissionResponse submit(CurrentActor actor, UUID spaceId, UUID assignmentId, String content,
                                     List<MultipartFile> files) {
        boolean completed = completed(loadLearnerSpace(actor, spaceId));
        Assignment assignment = findInSpace(assignmentId, spaceId);
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (!AssignmentRules.isOpen(assignment.getOpensAt(), now)) {
            throw ClassroomException.notFound("Không tìm thấy bài tập trong lớp học này.");
        }

        List<AssignmentSubmission> previous = submissionsOf(assignmentId, actor);
        if (previous.stream().anyMatch(AssignmentSubmission::isFinalized)) {
            throw ClassroomException.conflict("Bài tập đã được chấm điểm nên không thể nộp thêm.");
        }
        if (!previous.isEmpty()) {
            throw ClassroomException.conflict("Bạn đã nộp bài tập này. Hãy chỉnh sửa bài đã nộp thay vì nộp lại.");
        }
        if (!AssignmentRules.acceptsWork(assignment.getDueDate(), now, assignment.isAllowLate(), completed)) {
            throw ClassroomException.conflict(completed ? CLOSED_AFTER_COURSE : "Đã hết hạn nộp. Bài tập này không nhận nộp muộn.");
        }

        String cleanContent = normalizeContent(content);
        List<MultipartFile> chosen = fileValidator.nonEmpty(files);
        if (cleanContent == null && chosen.isEmpty()) {
            throw ClassroomException.field("content", "Vui lòng nhập nội dung trả lời hoặc chọn tệp bài làm.");
        }
        List<SubmissionFileSupport.PreparedFile> prepared = SubmissionFileSupport.prepare(fileValidator, chosen, "bai-lam");

        AssignmentSubmission saved = submissionRepository.save(AssignmentSubmission.builder()
                .assignment(assignment)
                .learner(actor.learner())
                .attemptNumber((short) 1)
                .submissionContent(cleanContent)
                .status(AssignmentSubmissionStatus.SUBMITTED)
                .finalized(false)
                .submittedAt(now)
                .build());
        insertFiles(saved.getSubmissionId(), prepared);
        if (notificationEvents != null) {
            notificationEvents.publish("assignment:" + saved.getSubmissionId() + ":submitted", "ASSIGNMENT", "Học viên đã nộp bài",
                    "Học viên vừa nộp bài \"" + assignment.getTitle() + "\". Bạn có thể chấm điểm sau khi hết hạn nộp.",
                    "/tutor/classrooms", java.util.List.of(assignment.getSpace().getTutor().getUser().getUserId()));
        }
        return toResponse(saved, assignment);
    }

    @Override
    @Transactional
    public SubmissionResponse update(CurrentActor actor, UUID spaceId, UUID assignmentId, UUID submissionId,
                                     String content, List<MultipartFile> files, List<UUID> removeFileIds) {
        boolean completed = completed(loadLearnerSpace(actor, spaceId));
        Assignment assignment = findInSpace(assignmentId, spaceId);
        AssignmentSubmission submission = findSubmission(submissionId, assignmentId);
        OffsetDateTime now = OffsetDateTime.now(clock);

        List<AssignmentSubmission> all = submissionsOf(assignmentId, actor);
        AssignmentSubmission latest = all.isEmpty() ? null : all.get(all.size() - 1);
        if (latest == null || !Objects.equals(latest.getSubmissionId(), submission.getSubmissionId())) {
            throw ClassroomException.forbidden("Bạn chỉ được chỉnh sửa bài nộp của chính mình.");
        }
        if (all.stream().anyMatch(AssignmentSubmission::isFinalized)) {
            throw ClassroomException.conflict("Bài tập đã được chấm điểm nên không thể chỉnh sửa bài nộp.");
        }
        // Quá hạn: chỉ sửa được khi gia sư cho nộp muộn (bài sửa sau hạn thành "Nộp muộn" vì giờ nộp = lúc sửa)
        if (!AssignmentRules.acceptsWork(assignment.getDueDate(), now, assignment.isAllowLate(), completed)) {
            throw ClassroomException.conflict(completed ? CLOSED_AFTER_COURSE
                    : "Đã quá hạn nộp và bài tập này không nhận nộp muộn nên không thể chỉnh sửa bài nộp.");
        }

        String cleanContent = normalizeContent(content);
        List<MultipartFile> chosen = fileValidator.nonEmpty(files);
        List<SubmissionFile> current = fileRepository.findBySubmissionIdOrderByCreatedAtAscFileNameAsc(submissionId);
        Set<UUID> toRemove = new HashSet<>(removeFileIds == null ? List.of() : removeFileIds);
        List<SubmissionFile> removed = current.stream().filter(f -> toRemove.contains(f.getFileId())).toList();
        if (removed.size() != toRemove.size()) {
            throw ClassroomException.notFound("Không tìm thấy tệp cần gỡ trong bài nộp này.");
        }
        int remaining = current.size() - removed.size() + chosen.size();
        if (remaining > MaterialFileValidator.MAX_FILES) {
            throw ClassroomException.field("file",
                    "Mỗi bài nộp có tối đa " + MaterialFileValidator.MAX_FILES + " tệp.");
        }
        if (cleanContent == null && remaining == 0) {
            throw ClassroomException.field("content",
                    "Bài nộp cần có nội dung trả lời hoặc ít nhất một tệp bài làm.");
        }
        List<SubmissionFileSupport.PreparedFile> prepared = SubmissionFileSupport.prepare(fileValidator, chosen, "bai-lam");

        fileRepository.deleteAll(removed);
        r2.deleteAfterCommit(removed.stream().map(f -> r2Key(f.getFileId())).toList());
        insertFiles(submissionId, prepared);
        submission.setSubmissionContent(cleanContent);
        submission.setSubmittedAt(now);
        AssignmentSubmission saved = submissionRepository.save(submission);
        if (notificationEvents != null) {
            // Mã sự kiện gắn với thời điểm nộp lại đã lưu (không dùng giờ hệ thống lúc gọi): xử lý lại không báo trùng.
            notificationEvents.publish("assignment:" + saved.getSubmissionId() + ":resubmitted:" + now.toInstant().toEpochMilli(), "ASSIGNMENT",
                    "Học viên đã cập nhật bài nộp",
                    learnerLabel(assignment) + " vừa chỉnh sửa bài nộp \"" + assignment.getTitle() + "\" (lớp \"" + assignment.getSpace().getTitle() + "\"). Bạn có thể xem lại bản mới nhất khi chấm điểm.",
                    "/tutor/classrooms", java.util.List.of(assignment.getSpace().getTutor().getUser().getUserId()));
        }
        return toResponse(saved, assignment);
    }

    @Override
    @Transactional
    public SubmissionResponse grade(CurrentActor actor, UUID spaceId, UUID assignmentId, UUID submissionId,
                                    GradeRequest request) {
        if (!actor.isTutor()) {
            throw ClassroomException.forbidden("Chỉ gia sư của lớp mới được chấm điểm bài tập.");
        }
        // Khóa học đã hoàn thành vẫn chấm được bài còn chờ
        LearningSpace space = classroomService.loadGradableSpace(actor, spaceId);
        Assignment assignment = findInSpace(assignmentId, spaceId);
        AssignmentSubmission submission = findSubmission(submissionId, assignmentId);
        OffsetDateTime now = OffsetDateTime.now(clock);

        List<AssignmentSubmission> all = submissionRepository
                .findByAssignment_AssignmentIdAndLearner_LearnerIdOrderByAttemptNumberAsc(
                        assignmentId, space.getLearner().getLearnerId());
        // Bài đã chấm: gia sư được sửa điểm (ghi đè điểm và nhận xét) trong REGRADE_DAYS ngày kể từ lần chấm đầu
        if (submission.isFinalized()) {
            return regrade(space, assignment, submission, request, now);
        }
        if (all.stream().anyMatch(AssignmentSubmission::isFinalized)) {
            throw ClassroomException.conflict("Bài tập này đã được chấm điểm.");
        }
        if (assignment.getDueDate() != null && !AssignmentRules.dueOver(assignment.getDueDate(), now)) {
            throw ClassroomException.conflict("Chỉ được chấm điểm sau khi hết hạn nộp bài.");
        }
        AssignmentSubmission latest = all.isEmpty() ? null : all.get(all.size() - 1);
        if (latest == null || !Objects.equals(latest.getSubmissionId(), submission.getSubmissionId())) {
            throw ClassroomException.conflict("Chỉ chấm được bài nộp hiện tại của học viên.");
        }

        BigDecimal grade = normalizeGrade(request == null ? null : request.grade(), assignment.getTotalPoints());
        String feedback = normalizeFeedback(request == null ? null : request.feedback());

        submission.setGrade(grade);
        submission.setTutorFeedback(feedback);
        submission.setFinalized(true);
        submission.setStatus(AssignmentSubmissionStatus.GRADED);
        submission.setGradedAt(now);
        AssignmentSubmission saved = submissionRepository.save(submission);
        if (notificationEvents != null) {
            notificationEvents.publish("assignment:" + saved.getSubmissionId() + ":graded", "ASSIGNMENT", "Bài tập đã được chấm điểm",
                    "Bài \"" + assignment.getTitle() + "\" đã có điểm: " + grade.stripTrailingZeros().toPlainString() + "/" + assignment.getTotalPoints().stripTrailingZeros().toPlainString() + ".",
                    "/learner/my-courses", java.util.List.of(space.getLearner().getUser().getUserId()));
        }
        return toResponse(saved, assignment);
    }

    /**
     * Sửa điểm bài đã chấm: ghi đè điểm và nhận xét gần nhất (nhận xét không bắt buộc), giữ nguyên thời điểm chấm đầu
     * để tính hạn sửa điểm; báo học viên điểm mới.
     */
    private SubmissionResponse regrade(LearningSpace space, Assignment assignment, AssignmentSubmission submission,
                                       GradeRequest request, OffsetDateTime now) {
        if (!AssignmentRules.canRegrade(submission.getGradedAt(), now, true, false)) {
            throw ClassroomException.conflict("Đã quá " + AssignmentRules.REGRADE_DAYS
                    + " ngày kể từ lần chấm đầu nên không thể sửa điểm bài tập này.");
        }
        BigDecimal oldGrade = submission.getGrade();
        BigDecimal grade = normalizeGrade(request == null ? null : request.grade(), assignment.getTotalPoints());
        String feedback = normalizeFeedback(request == null ? null : request.feedback());
        submission.setGrade(grade);
        submission.setTutorFeedback(feedback);
        AssignmentSubmission saved = submissionRepository.save(submission);
        boolean gradeChanged = oldGrade == null || oldGrade.compareTo(grade) != 0;
        if (notificationEvents != null) {
            String max = assignment.getTotalPoints().stripTrailingZeros().toPlainString();
            String content = gradeChanged
                    ? "Gia sư đã sửa điểm bài \"" + assignment.getTitle() + "\": "
                            + (oldGrade == null ? "" : oldGrade.stripTrailingZeros().toPlainString() + "/" + max + " → ")
                            + grade.stripTrailingZeros().toPlainString() + "/" + max + "."
                    : "Gia sư đã cập nhật nhận xét bài \"" + assignment.getTitle() + "\".";
            // Mỗi lần sửa là một sự kiện riêng (khóa có thời điểm) để học viên nhận đủ thông báo
            notificationEvents.publish("assignment:" + saved.getSubmissionId() + ":regraded:" + now.toInstant().toEpochMilli(),
                    "ASSIGNMENT", gradeChanged ? "Điểm bài tập đã được cập nhật" : "Nhận xét bài tập đã được cập nhật",
                    content, "/learner/my-courses", java.util.List.of(space.getLearner().getUser().getUserId()));
        }
        return toResponse(saved, assignment);
    }

    @Override
    @Transactional(readOnly = true)
    public SubmissionFileContent getFile(CurrentActor actor, UUID spaceId, UUID assignmentId, UUID submissionId,
                                         UUID fileId) {
        classroomService.loadAccessibleSpace(actor, spaceId);
        findInSpace(assignmentId, spaceId);
        findSubmission(submissionId, assignmentId);
        SubmissionFile file = fileRepository.findByFileIdAndSubmissionId(fileId, submissionId)
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy tệp bài làm."));
        byte[] data = r2.read(fileRepository.findFileData(file.getFileId()), r2Key(file.getFileId()));
        if (data == null || data.length == 0) {
            throw ClassroomException.notFound("Không tìm thấy tệp bài làm.");
        }
        MaterialFileType type = SubmissionFileSupport.typeOf(file.getFileName());
        return new SubmissionFileContent(data, type == null ? "application/octet-stream" : type.contentType,
                file.getFileName());
    }

    // ---------------------------------------------------------------------

    static final String CLOSED_AFTER_COURSE = "Khóa học đã kết thúc và bài tập này đã hết hạn nộp nên không thể nộp hoặc sửa bài.";

    private static boolean completed(LearningSpace space) {
        return space.getStatus() == com.kizuna.features.classroom.entity.LearningSpaceStatus.COMPLETED;
    }

    /** Học viên của lớp, lớp đang học hoặc đã hoàn thành (khi đó chỉ còn nộp / sửa bài trong hạn). */
    private LearningSpace loadLearnerSpace(CurrentActor actor, UUID spaceId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        if (!actor.isLearner()
                || !Objects.equals(actor.learner().getLearnerId(), space.getLearner().getLearnerId())) {
            throw ClassroomException.forbidden("Chỉ học viên của lớp mới được nộp bài tập.");
        }
        if (classroomService.isReadOnly(space) && !completed(space)) {
            throw ClassroomException.conflict("Lớp học đang ở chế độ chỉ xem nên không thể nộp hoặc sửa bài.");
        }
        return space;
    }

    private List<AssignmentSubmission> submissionsOf(UUID assignmentId, CurrentActor actor) {
        return submissionRepository.findByAssignment_AssignmentIdAndLearner_LearnerIdOrderByAttemptNumberAsc(
                assignmentId, actor.learner().getLearnerId());
    }

    private void insertFiles(UUID submissionId, List<SubmissionFileSupport.PreparedFile> prepared) {
        for (SubmissionFileSupport.PreparedFile f : prepared) {
            UUID fileId = UUID.randomUUID();
            MaterialFileType type = SubmissionFileSupport.typeOf(f.fileName());
            byte[] dbData = r2.put(r2Key(fileId), f.data(), type == null ? "application/octet-stream" : type.contentType);
            fileRepository.insertFile(fileId, submissionId, f.fileName(), f.data().length, dbData);
        }
    }

    /** Tên học viên của lớp để ghi vào thông báo; thiếu tên thì dùng chữ "Học viên". */
    private static String learnerLabel(Assignment assignment) {
        var learner = assignment.getSpace().getLearner();
        var user = learner == null ? null : learner.getUser();
        return user == null || user.getFullName() == null || user.getFullName().isBlank() ? "Học viên" : "Học viên " + user.getFullName();
    }

    private SubmissionResponse toResponse(AssignmentSubmission s, Assignment assignment) {
        return AssignmentMapper.toSubmissionResponse(s, assignment.getDueDate(),
                fileRepository.findBySubmissionIdOrderByCreatedAtAscFileNameAsc(s.getSubmissionId()));
    }

    private Assignment findInSpace(UUID assignmentId, UUID spaceId) {
        return assignmentRepository.findByAssignmentIdAndSpace_SpaceId(assignmentId, spaceId)
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy bài tập trong lớp học này."));
    }

    private AssignmentSubmission findSubmission(UUID submissionId, UUID assignmentId) {
        return submissionRepository.findBySubmissionIdAndAssignment_AssignmentId(submissionId, assignmentId)
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy bài nộp của bài tập này."));
    }

    static String normalizeContent(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String c = raw.strip();
        if (c.length() > CONTENT_MAX) {
            throw ClassroomException.field("content", "Nội dung trả lời tối đa " + CONTENT_MAX + " ký tự.");
        }
        return c;
    }

    static String normalizeFeedback(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String f = raw.strip();
        if (f.length() > FEEDBACK_MAX) {
            throw ClassroomException.field("feedback", "Nhận xét tối đa " + FEEDBACK_MAX + " ký tự.");
        }
        return f;
    }

    static BigDecimal normalizeGrade(BigDecimal raw, BigDecimal totalPoints) {
        if (raw == null) throw ClassroomException.field("grade", "Vui lòng nhập điểm.");
        BigDecimal g = raw.setScale(2, RoundingMode.HALF_UP);
        if (g.signum() < 0 || g.compareTo(totalPoints) > 0) {
            throw ClassroomException.field("grade",
                    "Điểm phải từ 0 đến " + totalPoints.stripTrailingZeros().toPlainString() + ".");
        }
        return g;
    }
}
