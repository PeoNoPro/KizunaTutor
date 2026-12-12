package com.kizuna.features.progress.service.impl;

import com.kizuna.features.progress.dto.FileAttachmentResponse;
import com.kizuna.features.progress.entity.AssignmentFile;
import com.kizuna.features.progress.entity.SubmissionFile;
import com.kizuna.features.progress.repository.AssignmentFileRepository;
import com.kizuna.features.progress.repository.SubmissionFileRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.dto.AssignmentDetailResponse;
import com.kizuna.features.progress.dto.AssignmentRequest;
import com.kizuna.features.progress.dto.AssignmentSummaryResponse;
import com.kizuna.features.progress.entity.Assignment;
import com.kizuna.features.progress.entity.AssignmentSubmission;
import com.kizuna.features.progress.mapper.AssignmentMapper;
import com.kizuna.features.progress.repository.AssignmentRepository;
import com.kizuna.features.progress.repository.AssignmentSubmissionRepository;
import com.kizuna.features.progress.service.AssignmentService;
import com.kizuna.features.progress.util.AssignmentRules;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class AssignmentServiceImpl implements AssignmentService {

    static final int TITLE_MAX = 150;
    static final int DESCRIPTION_MAX = 5000;
    static final BigDecimal POINTS_MIN = new BigDecimal("1");
    static final BigDecimal POINTS_MAX = new BigDecimal("999.99");
    static final BigDecimal POINTS_DEFAULT = new BigDecimal("100.00");

    private final ClassroomService classroomService;
    private final AssignmentRepository assignmentRepository;
    private final AssignmentSubmissionRepository submissionRepository;
    private final AssignmentFileRepository assignmentFileRepository;
    private final SubmissionFileRepository submissionFileRepository;
    private final com.kizuna.features.progress.service.AssignmentAttachmentService attachmentService;
    private final Clock clock;

    /** FE-12 (thêm 2026-11-10): thông báo tự động trong ứng dụng. Không bắt buộc, nên test dựng service bằng tay vẫn chạy. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.notification.service.NotificationEvents notificationEvents;

    @Autowired
    public AssignmentServiceImpl(ClassroomService classroomService, AssignmentRepository assignmentRepository,
                                 AssignmentSubmissionRepository submissionRepository,
                                 AssignmentFileRepository assignmentFileRepository,
                                 SubmissionFileRepository submissionFileRepository,
                                 com.kizuna.features.progress.service.AssignmentAttachmentService attachmentService) {
        this(classroomService, assignmentRepository, submissionRepository, assignmentFileRepository,
                submissionFileRepository, attachmentService, Clock.systemDefaultZone());
    }

    public AssignmentServiceImpl(ClassroomService classroomService, AssignmentRepository assignmentRepository,
                                 AssignmentSubmissionRepository submissionRepository,
                                 AssignmentFileRepository assignmentFileRepository,
                                 SubmissionFileRepository submissionFileRepository,
                                 com.kizuna.features.progress.service.AssignmentAttachmentService attachmentService,
                                 Clock clock) {
        this.classroomService = classroomService;
        this.assignmentRepository = assignmentRepository;
        this.submissionRepository = submissionRepository;
        this.assignmentFileRepository = assignmentFileRepository;
        this.submissionFileRepository = submissionFileRepository;
        this.attachmentService = attachmentService;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AssignmentSummaryResponse> list(CurrentActor actor, UUID spaceId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        OffsetDateTime now = OffsetDateTime.now(clock);
        boolean readOnly = classroomService.isReadOnly(space);
        boolean gradeLocked = classroomService.isGradeLocked(space);
        List<Assignment> assignments = assignmentRepository.findBySpace_SpaceIdOrderByCreatedAtDesc(spaceId).stream()
                .filter(a -> actor.isTutor() || AssignmentRules.isOpen(a.getOpensAt(), now))
                .toList();
        Map<UUID, List<FileAttachmentResponse>> filesByAssignment = assignments.isEmpty() ? Map.of()
                : assignmentFileRepository.findByAssignmentIdInOrderByCreatedAtAscFileNameAsc(
                                assignments.stream().map(Assignment::getAssignmentId).toList())
                        .stream()
                        .collect(Collectors.groupingBy(AssignmentFile::getAssignmentId, LinkedHashMap::new,
                                Collectors.mapping(FileAttachmentResponse::of, Collectors.toList())));
        // Bài nộp của cả lớp lấy MỘT lần (trước đây mỗi bài tập một truy vấn), nhóm theo bài tập, giữ thứ tự cũ → mới
        Map<UUID, List<AssignmentSubmission>> submissionsByAssignment = assignments.isEmpty() ? Map.of()
                : submissionRepository.findByAssignment_AssignmentIdInAndLearner_LearnerIdOrderByAttemptNumberAsc(
                                assignments.stream().map(Assignment::getAssignmentId).toList(), space.getLearner().getLearnerId())
                        .stream()
                        .collect(Collectors.groupingBy(s -> s.getAssignment().getAssignmentId()));
        return assignments.stream()
                .map(a -> toSummary(actor, a, submissionsByAssignment.getOrDefault(a.getAssignmentId(), List.of()), now,
                        readOnly, completed(space), gradeLocked, filesByAssignment.getOrDefault(a.getAssignmentId(), List.of())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, List<AssignmentSummaryResponse>> listForSpaces(CurrentActor actor, List<LearningSpace> spaces) {
        if (spaces.isEmpty()) return Map.of();
        OffsetDateTime now = OffsetDateTime.now(clock);
        Map<UUID, LearningSpace> spaceById = spaces.stream()
                .collect(Collectors.toMap(LearningSpace::getSpaceId, sp -> sp, (x, y) -> x, LinkedHashMap::new));
        List<Assignment> all = assignmentRepository.findBySpace_SpaceIdInOrderByCreatedAtDesc(spaceById.keySet()).stream()
                .filter(a -> actor.isTutor() || AssignmentRules.isOpen(a.getOpensAt(), now))
                .toList();
        List<UUID> ids = all.stream().map(Assignment::getAssignmentId).toList();
        Map<UUID, List<FileAttachmentResponse>> filesByAssignment = ids.isEmpty() ? Map.of()
                : assignmentFileRepository.findByAssignmentIdInOrderByCreatedAtAscFileNameAsc(ids).stream()
                        .collect(Collectors.groupingBy(AssignmentFile::getAssignmentId, LinkedHashMap::new,
                                Collectors.mapping(FileAttachmentResponse::of, Collectors.toList())));
        Map<UUID, List<AssignmentSubmission>> subsByAssignment = ids.isEmpty() ? Map.of()
                : submissionRepository.findByAssignment_AssignmentIdInOrderByAttemptNumberAsc(ids).stream()
                        .collect(Collectors.groupingBy(sub -> sub.getAssignment().getAssignmentId()));
        Map<UUID, List<AssignmentSummaryResponse>> result = new LinkedHashMap<>();
        spaceById.keySet().forEach(id -> result.put(id, new java.util.ArrayList<>()));
        for (Assignment a : all) {
            LearningSpace space = spaceById.get(a.getSpace().getSpaceId());
            if (space == null) continue;
            UUID learnerId = space.getLearner().getLearnerId();
            // Giống submissionsOf: chỉ bài nộp của học viên của lớp đó
            List<AssignmentSubmission> subs = subsByAssignment.getOrDefault(a.getAssignmentId(), List.of()).stream()
                    .filter(sub -> sub.getLearner() != null && learnerId.equals(sub.getLearner().getLearnerId()))
                    .toList();
            result.get(space.getSpaceId()).add(toSummary(actor, a, subs, now, classroomService.isReadOnly(space),
                    completed(space), classroomService.isGradeLocked(space),
                    filesByAssignment.getOrDefault(a.getAssignmentId(), List.of())));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public AssignmentDetailResponse detail(CurrentActor actor, UUID spaceId, UUID assignmentId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        Assignment assignment = findInSpace(assignmentId, spaceId);
        if (!actor.isTutor() && !AssignmentRules.isOpen(assignment.getOpensAt(), OffsetDateTime.now(clock))) {
            throw ClassroomException.notFound("Không tìm thấy bài tập trong lớp học này.");
        }
        List<AssignmentSubmission> submissions = submissionsOf(assignment, space);
        AssignmentSummaryResponse summary = toSummary(actor, assignment, submissions, OffsetDateTime.now(clock),
                classroomService.isReadOnly(space), completed(space), classroomService.isGradeLocked(space), filesOf(assignmentId));
        // Mỗi học viên một bài nộp: chỉ trả bài nộp hiện tại (dòng mới nhất nếu dữ liệu cũ còn nhiều lần nộp)
        List<AssignmentSubmission> current = submissions.isEmpty() ? List.of()
                : List.of(submissions.get(submissions.size() - 1));
        Map<UUID, List<SubmissionFile>> filesBySubmission = current.isEmpty() ? Map.of()
                : submissionFileRepository.findBySubmissionIdInOrderByCreatedAtAscFileNameAsc(
                                current.stream().map(AssignmentSubmission::getSubmissionId).toList())
                        .stream().collect(Collectors.groupingBy(SubmissionFile::getSubmissionId));
        return new AssignmentDetailResponse(summary, current.stream()
                .map(s -> AssignmentMapper.toSubmissionResponse(s, assignment.getDueDate(),
                        filesBySubmission.getOrDefault(s.getSubmissionId(), List.of())))
                .toList());
    }

    @Override
    @Transactional
    public AssignmentSummaryResponse create(CurrentActor actor, UUID spaceId, AssignmentRequest request,
                                            List<org.springframework.web.multipart.MultipartFile> files) {
        requireTutor(actor);
        LearningSpace space = classroomService.loadManageableSpace(actor, spaceId);
        OffsetDateTime now = OffsetDateTime.now(clock);
        AssignmentRequest req = request == null ? new AssignmentRequest(null, null, null, null) : request;

        String title = normalizeTitle(req.title());
        String description = normalizeDescription(req.description());
        if (req.dueDate() != null) requireFuture(req.dueDate(), now);
        requireOpensBeforeDue(req.opensAt(), req.dueDate());
        requireWithinCourse(space, req.opensAt(), req.dueDate());
        BigDecimal points = normalizePoints(req.totalPoints());

        Assignment saved = assignmentRepository.save(Assignment.builder()
                .space(space)
                .title(title)
                .description(description)
                .dueDate(req.dueDate())
                .totalPoints(points)
                .opensAt(req.opensAt())
                .allowLate(req.allowLate() == null || req.allowLate())
                .build());
        // Tệp đề bài lưu trong cùng giao dịch: tệp lỗi / thiếu cả nội dung lẫn tệp → hủy toàn bộ, bài tập không được tạo
        List<FileAttachmentResponse> attachments = attachmentService.applyChanges(saved, files, null);
        // Hẹn giờ mở: học viên chưa thấy bài nên chưa báo; tới giờ mở tác vụ nền (notifyOpened) mới báo
        if (AssignmentRules.isOpen(saved.getOpensAt(), now)) notifyPublished(saved, space);
        return toSummary(actor, saved, List.of(), now, false, false, false, attachments);
    }

    @Override
    @Transactional
    public AssignmentSummaryResponse update(CurrentActor actor, UUID spaceId, UUID assignmentId,
                                            AssignmentRequest request,
                                            List<org.springframework.web.multipart.MultipartFile> files,
                                            List<UUID> removeFileIds) {
        requireTutor(actor);
        LearningSpace space = classroomService.loadManageableSpace(actor, spaceId);
        Assignment assignment = findInSpace(assignmentId, spaceId);
        if (submissionRepository.existsByAssignment_AssignmentIdAndFinalizedTrue(assignmentId)) {
            throw ClassroomException.conflict("Bài tập đã có bài được chấm nên không thể chỉnh sửa.");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        AssignmentRequest req = request == null ? new AssignmentRequest(null, null, null, null) : request;

        String title = normalizeTitle(req.title());
        String description = normalizeDescription(req.description());
        BigDecimal points = normalizePoints(req.totalPoints());
        boolean dueChanged = !sameInstant(req.dueDate(), assignment.getDueDate());
        if (dueChanged && req.dueDate() != null) requireFuture(req.dueDate(), now);
        requireOpensBeforeDue(req.opensAt(), req.dueDate());
        // Chỉ kiểm tra giá trị gia sư vừa đổi: khóa bị kéo kết thúc sớm sau khi giao thì bài cũ vẫn sửa được phần khác
        requireWithinCourse(space, sameInstant(req.opensAt(), assignment.getOpensAt()) ? null : req.opensAt(),
                dueChanged ? req.dueDate() : null);
        // Ghi nhớ giá trị cũ để biết lần sửa này có đổi gì mà học viên cần biết không (FE-12).
        boolean contentChanged = !Objects.equals(title, assignment.getTitle())
                || !Objects.equals(description, assignment.getDescription())
                || points.compareTo(assignment.getTotalPoints()) != 0
                || !sameInstant(req.opensAt(), assignment.getOpensAt());
        // allowLate null = giữ như cũ (máy khách cũ không gửi ô này)
        boolean allowLate = req.allowLate() == null ? assignment.isAllowLate() : req.allowLate();
        boolean lateChanged = allowLate != assignment.isAllowLate();
        OffsetDateTime oldDue = assignment.getDueDate();
        boolean wasOpen = AssignmentRules.isOpen(assignment.getOpensAt(), now);

        assignment.setOpensAt(req.opensAt());
        assignment.setTitle(title);
        assignment.setDescription(description);
        assignment.setTotalPoints(points);
        assignment.setDueDate(req.dueDate());
        assignment.setAllowLate(allowLate);
        Assignment saved = assignmentRepository.save(assignment);
        // Thêm / gỡ / thay tệp đề bài trong cùng giao dịch; lỗi bất kỳ → hủy toàn bộ, bài tập giữ nguyên như trước
        List<FileAttachmentResponse> attachments = attachmentService.applyChanges(saved, files, removeFileIds);
        boolean filesChanged = (files != null && files.stream().anyMatch(f -> f != null && !f.isEmpty()))
                || (removeFileIds != null && !removeFileIds.isEmpty());
        boolean openNow = AssignmentRules.isOpen(saved.getOpensAt(), now);
        // Bài chưa tới giờ mở: học viên chưa thấy nên không báo. Vừa mở do gia sư dời giờ mở → báo "Có bài tập mới".
        if (openNow && !wasOpen) notifyPublished(saved, space);
        if (notificationEvents != null && openNow && wasOpen && (contentChanged || dueChanged || filesChanged || lateChanged)) {
            // Mã sự kiện gắn với trạng thái mới của bài tập (không dùng giờ hệ thống): xử lý lại cùng lần sửa không báo trùng.
            String state = Integer.toHexString(Objects.hash(title, description, points.stripTrailingZeros(),
                    req.opensAt() == null ? null : req.opensAt().toInstant(), req.dueDate() == null ? null : req.dueDate().toInstant(),
                    attachments.stream().map(FileAttachmentResponse::fileId).toList(), allowLate));
            String change = dueChanged
                    ? (req.dueDate() == null ? "bỏ hạn nộp" : "hạn nộp " + (oldDue == null ? "được đặt là " : "đổi thành ") + fe12When(req.dueDate()))
                    : lateChanged && !contentChanged && !filesChanged
                    ? (allowLate ? "bài tập nhận nộp muộn sau hạn nộp" : "bài tập không nhận nộp muộn sau hạn nộp")
                    : "nội dung bài tập đã được cập nhật";
            notificationEvents.publish("assignment:" + saved.getAssignmentId() + ":updated:" + state, "ASSIGNMENT", "Bài tập được cập nhật",
                    fe12Tutor(space) + " vừa sửa bài \"" + title + "\" trong lớp \"" + space.getTitle() + "\": " + change + ".",
                    "/learner/my-courses", java.util.List.of(space.getLearner().getUser().getUserId()));
        }
        return toSummary(actor, saved, submissionsOf(saved, space), now, false, false, false, attachments);
    }

    @Override
    @Transactional
    public void delete(CurrentActor actor, UUID spaceId, UUID assignmentId) {
        requireTutor(actor);
        LearningSpace space = classroomService.loadManageableSpace(actor, spaceId);
        Assignment assignment = findInSpace(assignmentId, spaceId);
        if (submissionRepository.existsByAssignment_AssignmentId(assignmentId)) {
            throw ClassroomException.conflict("Học viên đã nộp bài này nên không thể xóa.");
        }
        boolean wasOpen = AssignmentRules.isOpen(assignment.getOpensAt(), OffsetDateTime.now(clock));
        String title = assignment.getTitle();
        attachmentService.deleteAllOf(assignmentId);
        assignmentRepository.delete(assignment);
        // Học viên đã thấy bài thì báo bài đã bị gỡ; bài chưa tới giờ mở thì học viên chưa biết, không cần báo
        if (notificationEvents != null && wasOpen) {
            notificationEvents.publish("assignment:" + assignmentId + ":deleted", "ASSIGNMENT", "Bài tập đã bị gỡ",
                    fe12Tutor(space) + " đã gỡ bài \"" + title + "\" khỏi lớp \"" + space.getTitle() + "\". Bạn không cần nộp bài này nữa.",
                    "/learner/my-courses", java.util.List.of(space.getLearner().getUser().getUserId()));
        }
    }

    @Override
    @Transactional
    public int notifyOpened() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        List<Assignment> opened = assignmentRepository.findOpenedWithoutNotice(now, now.minusDays(OPEN_NOTICE_DAYS));
        opened.forEach(a -> notifyPublished(a, a.getSpace()));
        return opened.size();
    }

    /** Tới giờ mở mà máy chủ tắt quá chừng này ngày thì thôi không báo bài cũ nữa. */
    static final int OPEN_NOTICE_DAYS = 7;

    /** "Có bài tập mới" — mã sự kiện cố định theo bài nên gọi lại nhiều lần cũng chỉ một thông báo. */
    private void notifyPublished(Assignment a, LearningSpace space) {
        if (notificationEvents == null || space == null || space.getLearner() == null || space.getLearner().getUser() == null) return;
        notificationEvents.publish("assignment:" + a.getAssignmentId() + ":published", "ASSIGNMENT", "Có bài tập mới",
                fe12Tutor(space) + " vừa giao bài \"" + a.getTitle() + "\" trong lớp \"" + space.getTitle() + "\""
                        + (a.getDueDate() == null ? "." : ", hạn nộp " + fe12When(a.getDueDate()) + "."),
                "/learner/my-courses", java.util.List.of(space.getLearner().getUser().getUserId()));
    }

    // ---------------------------------------------------------------------

    private Assignment findInSpace(UUID assignmentId, UUID spaceId) {
        return assignmentRepository.findByAssignmentIdAndSpace_SpaceId(assignmentId, spaceId)
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy bài tập trong lớp học này."));
    }

    private List<AssignmentSubmission> submissionsOf(Assignment assignment, LearningSpace space) {
        return submissionRepository.findByAssignment_AssignmentIdAndLearner_LearnerIdOrderByAttemptNumberAsc(
                assignment.getAssignmentId(), space.getLearner().getLearnerId());
    }

    private List<FileAttachmentResponse> filesOf(UUID assignmentId) {
        return assignmentFileRepository.findByAssignmentIdOrderByCreatedAtAscFileNameAsc(assignmentId).stream()
                .map(FileAttachmentResponse::of).toList();
    }

    private AssignmentSummaryResponse toSummary(CurrentActor actor, Assignment a, List<AssignmentSubmission> subs,
                                                OffsetDateTime now, boolean readOnly, boolean completed,
                                                boolean gradeLocked, List<FileAttachmentResponse> attachments) {
        AssignmentSubmission latest = subs.isEmpty() ? null : subs.get(subs.size() - 1);
        boolean graded = subs.stream().anyMatch(AssignmentSubmission::isFinalized);
        OffsetDateTime gradedAt = subs.stream().filter(AssignmentSubmission::isFinalized)
                .map(AssignmentSubmission::getGradedAt).filter(Objects::nonNull).findFirst().orElse(null);
        return AssignmentSummaryResponse.builder()
                .assignmentId(a.getAssignmentId())
                .title(a.getTitle())
                .description(a.getDescription())
                .dueDate(a.getDueDate())
                .totalPoints(a.getTotalPoints())
                .attachments(attachments)
                .createdAt(a.getCreatedAt())
                .dueOver(AssignmentRules.dueOver(a.getDueDate(), now))
                .opensAt(a.getOpensAt())
                .opened(AssignmentRules.isOpen(a.getOpensAt(), now))
                .allowLate(a.isAllowLate())
                .submissionState(AssignmentRules.state(a.getDueDate(), now, latest))
                .attemptCount(subs.size())
                .grade(subs.stream().filter(AssignmentSubmission::isFinalized).map(AssignmentSubmission::getGrade)
                        .filter(Objects::nonNull).findFirst().orElse(null))
                // Lớp đã hoàn thành: học viên vẫn nộp / sửa bài còn hạn (không nhận nộp muộn)
                .canSubmit(actor.isLearner() && !graded && subs.isEmpty()
                        && AssignmentRules.learnerCanWork(a.getDueDate(), now, a.isAllowLate(), readOnly, completed))
                .canEditSubmission(actor.isLearner() && !graded && latest != null
                        && AssignmentRules.learnerCanWork(a.getDueDate(), now, a.isAllowLate(), readOnly, completed))
                .canGrade(actor.isTutor()
                        && AssignmentRules.canGrade(a.getDueDate(), now, latest != null, graded, gradeLocked))
                .canRegrade(actor.isTutor() && AssignmentRules.canRegrade(gradedAt, now, graded, gradeLocked))
                .regradeDeadline(actor.isTutor() ? AssignmentRules.regradeDeadline(gradedAt) : null)
                .canEdit(actor.isTutor() && !readOnly && !graded)
                .build();
    }

    private static boolean completed(LearningSpace space) {
        return space.getStatus() == com.kizuna.features.classroom.entity.LearningSpaceStatus.COMPLETED;
    }

    private static void requireTutor(CurrentActor actor) {
        if (!actor.isTutor()) {
            throw ClassroomException.forbidden("Chỉ gia sư của lớp mới được giao và chỉnh sửa bài tập.");
        }
    }

    private static boolean sameInstant(OffsetDateTime a, OffsetDateTime b) {
        if (a == null || b == null) return a == b;
        return a.isEqual(b);
    }

    /** Thời gian mở bài (nếu có) phải trước hạn nộp (nếu có). */
    /** Giờ mở và hạn nộp không được sau ngày kết thúc khóa (null = không kiểm tra). */
    private void requireWithinCourse(LearningSpace space, OffsetDateTime opensAt, OffsetDateTime dueDate) {
        if (opensAt == null && dueDate == null) return;
        java.time.LocalDate end = classroomService.courseEndDate(space);
        if (end == null) return;
        String date = AssignmentRules.courseEndLabel(end);
        if (AssignmentRules.afterCourseEnd(opensAt, end)) {
            throw ClassroomException.field("opensAt", "Thời gian mở bài không được sau ngày kết thúc khóa học (" + date + ").");
        }
        if (AssignmentRules.afterCourseEnd(dueDate, end)) {
            throw ClassroomException.field("dueDate", "Hạn nộp không được sau ngày kết thúc khóa học (" + date + ").");
        }
    }

    private static void requireOpensBeforeDue(OffsetDateTime opensAt, OffsetDateTime dueDate) {
        if (opensAt != null && dueDate != null && !opensAt.isBefore(dueDate)) {
            throw ClassroomException.field("opensAt", "Thời gian mở bài phải trước hạn nộp.");
        }
    }

    private static void requireFuture(OffsetDateTime dueDate, OffsetDateTime now) {
        if (!dueDate.isAfter(now)) {
            throw ClassroomException.field("dueDate", "Hạn nộp phải là thời điểm trong tương lai.");
        }
    }

    static String normalizeTitle(String raw) {
        String title = raw == null ? "" : raw.strip();
        if (title.isEmpty()) throw ClassroomException.field("title", "Vui lòng nhập tiêu đề bài tập.");
        if (title.length() > TITLE_MAX) {
            throw ClassroomException.field("title", "Tiêu đề bài tập tối đa " + TITLE_MAX + " ký tự.");
        }
        return title;
    }

    static String normalizeDescription(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String d = raw.strip();
        if (d.length() > DESCRIPTION_MAX) {
            throw ClassroomException.field("description", "Mô tả bài tập tối đa " + DESCRIPTION_MAX + " ký tự.");
        }
        return d;
    }

    static BigDecimal normalizePoints(BigDecimal raw) {
        if (raw == null) return POINTS_DEFAULT;
        BigDecimal p = raw.setScale(2, RoundingMode.HALF_UP);
        if (p.compareTo(POINTS_MIN) < 0 || p.compareTo(POINTS_MAX) > 0) {
            throw ClassroomException.field("totalPoints", "Điểm tối đa phải từ 1 đến 999,99.");
        }
        return p;
    }
    /** FE-12: giờ hiển thị trong thông báo (giờ Việt Nam). */
    /** Tên gia sư của lớp để ghi vào thông báo; thiếu tên thì dùng chữ "Gia sư". */
    private static String fe12Tutor(com.kizuna.features.classroom.entity.LearningSpace space) {
        var user = space.getTutor() == null ? null : space.getTutor().getUser();
        return user == null || user.getFullName() == null || user.getFullName().isBlank()
                ? "Gia sư" : "Gia sư " + user.getFullName();
    }

    private static String fe12When(java.time.OffsetDateTime time) {
        return time == null ? "" : time.atZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy"));
    }
}
