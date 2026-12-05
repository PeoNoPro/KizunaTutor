package com.kizuna.features.classroom.service.impl;

import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.core.repository.LearnerRepository;
import com.kizuna.features.classroom.dto.ClassScheduleRequest;
import com.kizuna.features.classroom.dto.ClassScheduleResponse;
import com.kizuna.features.classroom.dto.ClassroomCourseRequest;
import com.kizuna.features.classroom.dto.ClassroomCreateRequest;
import com.kizuna.features.classroom.dto.ClassroomSummaryResponse;
import com.kizuna.features.classroom.dto.EligibleLearnerResponse;
import com.kizuna.features.classroom.entity.ClassSchedule;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.repository.ClassScheduleRepository;
import com.kizuna.features.classroom.repository.LearningMaterialRepository;
import com.kizuna.features.classroom.repository.LearningSpaceRepository;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.ClassScheduleRules;
import com.kizuna.features.classroom.util.ClassSessionCalendar;
import com.kizuna.features.classroom.util.CurrentActor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class ClassroomServiceImpl implements ClassroomService {

    static final int TITLE_MAX = 150;
    static final int MAX_TOTAL_SESSIONS = 500;
    // Lớp chờ học viên xác nhận cũng giữ ca và chặn mở thêm lớp với cùng học viên
    static final List<LearningSpaceStatus> OPEN_STATUSES = List.of(LearningSpaceStatus.ACTIVE, LearningSpaceStatus.PAUSED,
            LearningSpaceStatus.PENDING_CONFIRM);
    private static final DateTimeFormatter DD_MM_YYYY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    /** Học viên có chừng này giờ (tính từ lúc gia sư tạo lớp) để xác nhận lớp; quá hạn thì lớp đóng. */
    public static final int CONFIRM_HOURS = 24;
    private static final String LEARNER_CLASSES_PATH = "/pages/my-courses/";

    private final LearningSpaceRepository spaceRepository;
    private final LearningMaterialRepository materialRepository;
    private final LearnerRepository learnerRepository;
    private final ClassScheduleRepository scheduleRepository;
    private final ClassScheduleRules scheduleRules;
    private final ClassSessionCalendar calendar;
    private final Clock clock;

    /** Thông báo tự động (FE-12). Không bắt buộc, nên test dựng service bằng tay vẫn chạy. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.notification.service.NotificationEvents notificationEvents;

    /**
     * Gói hội viên của gia sư (FE-12, feature payment): MỘT nguồn duy nhất, giống CurrentUserResolver (hỏi qua Service công khai,
     * không đọc cột tutors.membership_status). Null khi unit test dựng tay → coi như gia sư còn gói.
     */
    private com.kizuna.features.payment.service.TutorMembershipService membershipService;

    @Autowired
    public void setMembershipService(com.kizuna.features.payment.service.TutorMembershipService membershipService) {
        this.membershipService = membershipService;
    }

    /** Gia sư còn gói hội viên hôm nay (giờ Việt Nam) không – cùng quy tắc với CurrentUserResolver. */
    private boolean tutorHasMembership(LearningSpace space) {
        return membershipService == null || space.getTutor() == null
                || membershipService.hasActiveMembership(space.getTutor().getTutorId(), LocalDate.now(clock.withZone(ClassScheduleRules.VN_ZONE)));
    }

    /** Thông báo thay đổi khóa học cho học viên (FE-12). Không bắt buộc, như trên. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.classroom.service.ClassroomNotifier notifier;

    @Autowired
    public ClassroomServiceImpl(LearningSpaceRepository spaceRepository, LearningMaterialRepository materialRepository,
                                LearnerRepository learnerRepository, ClassScheduleRepository scheduleRepository,
                                ClassScheduleRules scheduleRules, ClassSessionCalendar calendar) {
        this(spaceRepository, materialRepository, learnerRepository, scheduleRepository, scheduleRules, calendar,
                Clock.system(ClassScheduleRules.VN_ZONE));
    }

    public ClassroomServiceImpl(LearningSpaceRepository spaceRepository, LearningMaterialRepository materialRepository,
                                LearnerRepository learnerRepository, ClassScheduleRepository scheduleRepository,
                                ClassScheduleRules scheduleRules, ClassSessionCalendar calendar, Clock clock) {
        this.spaceRepository = spaceRepository;
        this.materialRepository = materialRepository;
        this.learnerRepository = learnerRepository;
        this.scheduleRepository = scheduleRepository;
        this.scheduleRules = scheduleRules;
        this.calendar = calendar;
        this.clock = clock;
    }

    @Override
    @Transactional
    public List<ClassroomSummaryResponse> listMine(CurrentActor actor) {
        List<LearningSpace> spaces = actor.isTutor()
                ? spaceRepository.findByTutor_TutorIdOrderByCreatedAtDesc(actor.tutor().getTutorId())
                : spaceRepository.findByLearner_LearnerIdOrderByCreatedAtDesc(actor.learner().getLearnerId());
        if (spaces.isEmpty()) return List.of();
        List<ClassSessionCalendar.SpaceData> data = calendar.load(spaces);
        java.util.Map<UUID, ClassSessionCalendar.Progress> progress =
                ClassSessionCalendar.progressOf(data, LocalDateTime.now(clock));
        // Lớp đã học xong buổi cuối → "Đã hoàn thành" (tính khi truy cập)
        calendar.completeFinished(spaces, progress);
        // Lịch hằng tuần và số tài liệu lấy một lần cho mọi lớp (không truy vấn riêng từng lớp)
        Map<UUID, List<ClassScheduleResponse>> slots = activeSlotsOf(data);
        Map<UUID, Long> materialCounts = materialCountsOf(spaces);
        // Lớp đang hoạt động / tạm dừng lên trước, lớp đã kết thúc xuống cuối (giữ thứ tự mới nhất trong từng nhóm)
        return spaces.stream()
                .sorted(Comparator.comparing((LearningSpace sp) -> !OPEN_STATUSES.contains(sp.getStatus())))
                .map(space -> toSummary(space, actor, progress.get(space.getSpaceId()),
                        materialCounts.getOrDefault(space.getSpaceId(), 0L),
                        slots.getOrDefault(space.getSpaceId(), List.of())))
                .toList();
    }

    /** Buổi hằng tuần còn hiệu lực của từng lớp, xếp theo thứ rồi giờ bắt đầu (giống findBySpace_SpaceIdOrderBy...). */
    private static Map<UUID, List<ClassScheduleResponse>> activeSlotsOf(List<ClassSessionCalendar.SpaceData> data) {
        Map<UUID, List<ClassScheduleResponse>> result = new HashMap<>();
        for (ClassSessionCalendar.SpaceData d : data) {
            result.put(d.space().getSpaceId(), d.slots().stream()
                    .filter(s -> s.getActiveUntil() == null)
                    .sorted(Comparator.comparing(ClassSchedule::getDayOfWeek).thenComparing(ClassSchedule::getStartTime))
                    .map(ClassScheduleResponse::of)
                    .toList());
        }
        return result;
    }

    private Map<UUID, Long> materialCountsOf(List<LearningSpace> spaces) {
        Map<UUID, Long> result = new HashMap<>();
        List<Object[]> rows = materialRepository.countBySpaceIds(spaces.stream().map(LearningSpace::getSpaceId).toList());
        if (rows != null) {
            for (Object[] row : rows) result.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return result;
    }

    @Override
    @Transactional
    public List<EligibleLearnerResponse> listEligibleLearners(CurrentActor actor) {
        Tutor tutor = requireTutor(actor);
        // Lớp đã học xong không còn chặn việc mở lớp mới với học viên đó
        completeFinishedOfTutor(tutor.getTutorId());
        List<UUID> ids = spaceRepository.findEligibleLearnerIds(tutor.getTutorId());
        if (ids.isEmpty()) return List.of();
        // Hình thức học theo yêu cầu kết nối: lấy cho mọi học viên trong 1 query (tránh N+1)
        Map<String, Object[]> deliveries = new HashMap<>();
        for (Object[] row : spaceRepository.findAcceptedConnectionDeliveries(tutor.getTutorId(), ids)) {
            deliveries.put(String.valueOf(row[0]), new Object[]{row[1], row[2]});
        }
        // Ca hằng tuần học viên đã chọn khi kết nối (kèm giờ kết thúc theo môn): form tạo lớp điền sẵn, gia sư chỉ chọn số buổi
        Map<String, List<EligibleLearnerResponse.Slot>> chosen = new HashMap<>();
        for (Object[] row : spaceRepository.findAcceptedConnectionSlots(tutor.getTutorId(), ids)) {
            chosen.computeIfAbsent(String.valueOf(row[0]), k -> new java.util.ArrayList<>())
                    .add(new EligibleLearnerResponse.Slot(((Number) row[1]).intValue(), (String) row[2], endOf(row)));
        }
        return learnerRepository.findAllById(ids).stream()
                .map(learner -> {
                    User u = learner.getUser();
                    Object[] delivery = deliveries.get(String.valueOf(learner.getLearnerId()));
                    return new EligibleLearnerResponse(learner.getLearnerId(), u.getFullName(), u.getEmail(), u.getAvatarUrl(),
                            delivery == null ? null : (String) delivery[0],
                            delivery == null ? null : (String) delivery[1],
                            chosen.getOrDefault(String.valueOf(learner.getLearnerId()), List.of()));
                })
                .sorted(Comparator.comparing(EligibleLearnerResponse::fullName, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse create(CurrentActor actor, ClassroomCreateRequest request) {
        Tutor tutor = requireTutor(actor);
        if (request == null || request.learnerId() == null) {
            throw ClassroomException.field("learnerId", "Vui lòng chọn học viên.");
        }
        String title = normalizeTitle(request.title());
        List<ClassScheduleRequest> slots = request.schedules();
        ClassScheduleRules.validateNewList(slots);
        LocalDate today = LocalDate.now(clock);
        LocalDate startDate = validateStartDate(request.startDate(), today);
        int totalSessions = validateTotalSessions(request.totalSessions(), 0, slots.size());

        Learner learner = learnerRepository.findById(request.learnerId())
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy học viên đã chọn."));
        if (!spaceRepository.hasAcceptedConnection(tutor.getTutorId(), learner.getLearnerId())) {
            throw ClassroomException.forbidden("Học viên này chưa được kết nối với bạn nên chưa thể thêm vào lớp học.");
        }
        completeFinishedOfTutor(tutor.getTutorId());
        if (spaceRepository.existsByTutor_TutorIdAndLearner_LearnerIdAndStatusIn(
                tutor.getTutorId(), learner.getLearnerId(), OPEN_STATUSES)) {
            if (spaceRepository.existsByTutor_TutorIdAndLearner_LearnerIdAndStatusIn(
                    tutor.getTutorId(), learner.getLearnerId(), List.of(LearningSpaceStatus.PENDING_CONFIRM))) {
                throw ClassroomException.conflict("Học viên này đang có một lớp chờ xác nhận với bạn. "
                        + "Hãy chờ học viên phản hồi hoặc hủy lớp đó trước khi tạo lớp mới.");
            }
            throw ClassroomException.conflict("Học viên này đã có lớp học đang hoạt động với bạn.");
        }
        ensureMatchesChosenSlots(tutor.getTutorId(), learner.getLearnerId(), slots);
        scheduleRules.ensureNoConflict(tutor.getTutorId(), learner.getLearnerId(), null, null, startDate, slots);

        // Hình thức học: gia sư không chọn thì lấy theo yêu cầu kết nối đã nhận
        String mode = request.learningMode();
        String location = request.locationDetails();
        if (mode == null || mode.isBlank()) {
            Object[] accepted = spaceRepository.findAcceptedConnectionDelivery(tutor.getTutorId(), learner.getLearnerId())
                    .stream().findFirst().orElse(null);
            mode = accepted == null ? null : (String) accepted[0];
            if (location == null || location.isBlank()) location = accepted == null ? null : (String) accepted[1];
        }
        LearningSpace space = LearningSpace.builder()
                .tutor(tutor)
                .learner(learner)
                .title(title)
                // Học viên xác nhận (thời lượng ca, số buổi) trong CONFIRM_HOURS giờ thì lớp mới hoạt động
                .status(LearningSpaceStatus.PENDING_CONFIRM)
                .courseStartDate(startDate)
                .totalSessions(totalSessions)
                .build();
        applyDelivery(space, mode, request.meetingLink(), location);
        LearningSpace saved = spaceRepository.save(space);
        OffsetDateTime activeFrom = ClassSessionCalendar.activeFromFor(saved, OffsetDateTime.now(clock));
        scheduleRepository.saveAll(slots.stream().map(slot -> ClassSchedule.builder()
                .space(saved)
                .dayOfWeek(slot.dayOfWeek())
                .startTime(slot.startTime())
                .endTime(slot.endTime())
                .activeFrom(activeFrom)
                .build()).toList());
        notifyLearnerClassCreated(saved, tutor, slots);
        return toSummary(saved, actor);
    }

    /**
     * Lịch lớp phải đúng các ca (thứ + giờ bắt đầu) học viên đã chọn trong yêu cầu kết nối được nhận gần nhất;
     * gia sư chỉ chọn giờ kết thúc (thời lượng). Kết nối kiểu cũ không có ca thì không kiểm tra.
     */
    /** Cột giờ kết thúc (row[3]) của findAcceptedConnectionSlots; null với yêu cầu cũ hoặc truy vấn thiếu cột. */
    private static String endOf(Object[] row) {
        return row.length > 3 && row[3] != null ? (String) row[3] : null;
    }

    private void ensureMatchesChosenSlots(UUID tutorId, UUID learnerId, List<ClassScheduleRequest> slots) {
        // "thứ HH:mm" → giờ kết thúc theo môn ("" = yêu cầu cũ chưa có, gia sư tự chọn)
        Map<String, String> chosen = new java.util.TreeMap<>();
        for (Object[] row : spaceRepository.findAcceptedConnectionSlots(tutorId, List.of(learnerId))) {
            String end = endOf(row);
            chosen.put(((Number) row[1]).intValue() + " " + row[2], end == null ? "" : end);
        }
        if (chosen.isEmpty()) return;
        java.time.format.DateTimeFormatter hhmm = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
        Map<String, String> requested = new java.util.TreeMap<>();
        for (ClassScheduleRequest s : slots) requested.put(s.dayOfWeek() + " " + s.startTime().format(hhmm), s.endTime().format(hhmm));
        if (!chosen.keySet().equals(requested.keySet()) || slots.size() != chosen.size()) {
            throw ClassroomException.field("schedules",
                    "Lịch học phải theo đúng các ca học viên đã chọn khi kết nối; bạn chỉ chọn số buổi.");
        }
        chosen.forEach((key, end) -> {
            if (!end.isEmpty() && !end.equals(requested.get(key))) {
                throw ClassroomException.field("schedules",
                        "Thời lượng mỗi ca phải đúng theo môn học viên đã chọn khi kết nối (ca bắt đầu "
                                + key.substring(key.indexOf(' ') + 1) + " kết thúc lúc " + end + ").");
            }
        });
    }

    /** Gia sư tạo lớp: học viên nhận lịch, thời lượng, số buổi và xác nhận trong CONFIRM_HOURS giờ. */
    private void notifyLearnerClassCreated(LearningSpace space, Tutor tutor, List<ClassScheduleRequest> slots) {
        if (notificationEvents == null || space.getLearner() == null || space.getLearner().getUser() == null) return;
        java.time.format.DateTimeFormatter hhmm = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
        String schedule = slots.stream()
                .sorted(Comparator.comparing(ClassScheduleRequest::dayOfWeek).thenComparing(ClassScheduleRequest::startTime))
                .map(sl -> ClassScheduleRules.dayLabel(sl.dayOfWeek()) + " " + sl.startTime().format(hhmm) + "–" + sl.endTime().format(hhmm))
                .collect(java.util.stream.Collectors.joining(", "));
        String start = space.getCourseStartDate() == null ? ""
                : ", bắt đầu " + space.getCourseStartDate().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String tutorName = tutor.getUser() != null ? tutor.getUser().getFullName() : "Gia sư";
        notificationEvents.publish("classroom:" + space.getSpaceId() + ":created", "CONNECTION",
                "Gia sư đã tạo lớp học, chờ bạn xác nhận",
                tutorName + " đã tạo lớp \"" + space.getTitle() + "\": " + space.getTotalSessions() + " buổi (" + schedule + ")" + start
                        + ". Hãy xác nhận hoặc từ chối trong " + CONFIRM_HOURS + " giờ.",
                LEARNER_CLASSES_PATH, List.of(space.getLearner().getUser().getUserId()));
    }

    // ------------------------------------------------------------------ học viên xác nhận lớp

    @Override
    @Transactional
    public ClassroomSummaryResponse confirm(CurrentActor actor, UUID spaceId) {
        LearningSpace space = loadPendingOfLearner(actor, spaceId);
        space.setStatus(LearningSpaceStatus.ACTIVE);
        // Buổi học tính từ lúc xác nhận (hoặc ngày bắt đầu khóa nếu muộn hơn), không tính khoảng thời gian chờ xác nhận
        OffsetDateTime activeFrom = ClassSessionCalendar.activeFromFor(space, OffsetDateTime.now(clock));
        scheduleRepository.findBySpace_SpaceIdOrderByDayOfWeekAscStartTimeAsc(space.getSpaceId())
                .forEach(slot -> slot.setActiveFrom(activeFrom));
        LearningSpace saved = spaceRepository.save(space);
        notifyTutor(saved, "confirmed", "Học viên đã xác nhận lớp học",
                learnerName(saved) + " đã xác nhận lớp \"" + saved.getTitle() + "\". Lớp học bắt đầu hoạt động.");
        return toSummary(saved, actor);
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse decline(CurrentActor actor, UUID spaceId, String rawReason) {
        String reason = rawReason == null ? "" : rawReason.strip();
        if (reason.isEmpty()) {
            throw ClassroomException.field("reason", "Vui lòng nhập lý do từ chối để gia sư điều chỉnh lớp học.");
        }
        if (reason.length() > 1000) {
            throw ClassroomException.field("reason", "Lý do tối đa 1000 ký tự.");
        }
        LearningSpace space = loadPendingOfLearner(actor, spaceId);
        space.setStatus(LearningSpaceStatus.CLOSED);
        space.setStatusNote(reason);
        LearningSpace saved = spaceRepository.save(space);
        notifyTutor(saved, "declined", "Học viên từ chối lớp học",
                learnerName(saved) + " từ chối lớp \"" + saved.getTitle() + "\". Lý do: " + reason
                        + " Bạn có thể tạo lại lớp với thời lượng, số buổi phù hợp.");
        return toSummary(saved, actor);
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse withdraw(CurrentActor actor, UUID spaceId) {
        spaceRepository.lockById(spaceId);
        LearningSpace space = loadAccessibleSpace(actor, spaceId);
        if (!isTutorOf(actor, space)) {
            throw ClassroomException.forbidden("Chỉ gia sư của lớp mới được hủy lớp đang chờ xác nhận.");
        }
        if (space.getStatus() != LearningSpaceStatus.PENDING_CONFIRM) {
            throw ClassroomException.conflict("Lớp học này không còn chờ học viên xác nhận nên không thể hủy.");
        }
        space.setStatus(LearningSpaceStatus.CLOSED);
        space.setStatusNote("Gia sư đã hủy lớp trước khi học viên xác nhận");
        LearningSpace saved = spaceRepository.save(space);
        if (notificationEvents != null && saved.getLearner() != null && saved.getLearner().getUser() != null) {
            String tutorName = saved.getTutor().getUser() != null ? saved.getTutor().getUser().getFullName() : "Gia sư";
            notificationEvents.publish("classroom:" + saved.getSpaceId() + ":withdrawn", "CONNECTION",
                    "Gia sư đã hủy lớp học đang chờ xác nhận",
                    tutorName + " đã hủy lớp \"" + saved.getTitle() + "\" trước khi bạn xác nhận. Bạn không cần làm gì thêm.",
                    LEARNER_CLASSES_PATH, List.of(saved.getLearner().getUser().getUserId()));
        }
        return toSummary(saved, actor);
    }

    @Override
    @Transactional
    public int closeUnconfirmed() {
        List<LearningSpace> stale = spaceRepository.findByStatusAndCreatedAtBefore(
                LearningSpaceStatus.PENDING_CONFIRM, OffsetDateTime.now(clock).minusHours(CONFIRM_HOURS));
        for (LearningSpace space : stale) {
            space.setStatus(LearningSpaceStatus.CLOSED);
            space.setStatusNote("Học viên chưa xác nhận trong " + CONFIRM_HOURS + " giờ");
            spaceRepository.save(space);
            notifyTutor(space, "expired", "Lớp học chưa được học viên xác nhận",
                    learnerName(space) + " chưa xác nhận lớp \"" + space.getTitle() + "\" trong " + CONFIRM_HOURS
                            + " giờ nên lớp đã đóng. Bạn có thể liên hệ học viên và tạo lại lớp.");
        }
        return stale.size();
    }

    private LearningSpace loadPendingOfLearner(CurrentActor actor, UUID spaceId) {
        // Khóa dòng lớp TRƯỚC khi đọc: hai thao tác xác nhận / từ chối / gia sư hủy gửi cùng lúc chạy lần lượt,
        // thao tác sau đọc trạng thái mới nhất (không còn PENDING_CONFIRM) nên bị từ chối
        spaceRepository.lockById(spaceId);
        LearningSpace space = loadAccessibleSpace(actor, spaceId);
        if (!isLearnerOf(actor, space)) {
            throw ClassroomException.forbidden("Chỉ học viên của lớp mới được xác nhận lớp học.");
        }
        if (space.getStatus() != LearningSpaceStatus.PENDING_CONFIRM) {
            throw ClassroomException.conflict("Lớp học này không còn chờ bạn xác nhận.");
        }
        if (space.getCreatedAt() != null
                && space.getCreatedAt().isBefore(OffsetDateTime.now(clock).minusHours(CONFIRM_HOURS))) {
            throw ClassroomException.conflict("Đã quá hạn xác nhận lớp học. Hãy liên hệ gia sư để tạo lại lớp.");
        }
        return space;
    }

    private static String learnerName(LearningSpace space) {
        User u = space.getLearner().getUser();
        return u != null && u.getFullName() != null ? u.getFullName() : "Học viên";
    }

    private void notifyTutor(LearningSpace space, String key, String title, String content) {
        if (notificationEvents == null || space.getTutor().getUser() == null) return;
        notificationEvents.publish("classroom:" + space.getSpaceId() + ":" + key, "CONNECTION", title, content,
                "/tutor/classrooms", List.of(space.getTutor().getUser().getUserId()));
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse getDetail(CurrentActor actor, UUID spaceId) {
        LearningSpace space = loadAccessibleSpace(actor, spaceId);
        ClassSessionCalendar.Progress progress = calendar.progress(space, LocalDateTime.now(clock));
        calendar.completeFinished(List.of(space), java.util.Map.of(space.getSpaceId(), progress));
        return toSummary(space, actor, progress);
    }

    /** Các lớp đang hoạt động của gia sư đã học xong buổi cuối → "Đã hoàn thành". */
    private void completeFinishedOfTutor(UUID tutorId) {
        calendar.completeFinished(spaceRepository.findByTutor_TutorIdOrderByCreatedAtDesc(tutorId), LocalDateTime.now(clock));
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse rename(CurrentActor actor, UUID spaceId, String rawTitle) {
        LearningSpace space = loadManageableSpace(actor, spaceId);
        space.setTitle(normalizeTitle(rawTitle));
        return toSummary(spaceRepository.save(space), actor);
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse updateCourse(CurrentActor actor, UUID spaceId, ClassroomCourseRequest request) {
        LearningSpace space = loadManageableSpace(actor, spaceId);
        spaceRepository.lockById(space.getSpaceId());
        LocalDateTime now = LocalDateTime.now(clock);
        int started = calendar.progress(space, now).startedSessions();
        int weekly = (int) scheduleRepository.countBySpace_SpaceId(space.getSpaceId());
        int total = validateTotalSessions(request == null ? null : request.totalSessions(), started, weekly);

        LocalDate newStart = request == null ? null : request.startDate();
        LocalDate currentStart = ClassSessionCalendar.startDateOf(space);
        if (newStart != null && !newStart.equals(currentStart)) {
            if (started > 0) {
                throw ClassroomException.field("startDate", "Khóa học đã có buổi diễn ra nên không thể đổi ngày bắt đầu.");
            }
            validateStartDate(newStart, now.toLocalDate());
            space.setCourseStartDate(newStart);
            OffsetDateTime activeFrom = ClassSessionCalendar.activeFromFor(space, OffsetDateTime.now(clock));
            scheduleRepository.findBySpace_SpaceIdOrderByDayOfWeekAscStartTimeAsc(space.getSpaceId())
                    .forEach(slot -> slot.setActiveFrom(activeFrom));
        }
        Integer oldTotal = space.getTotalSessions();
        space.setTotalSessions(total);
        LearningSpace savedCourse = spaceRepository.save(space);
        if (notifier != null) notifier.courseChanged(savedCourse, currentStart, oldTotal, ClassSessionCalendar.startDateOf(savedCourse), savedCourse.getTotalSessions());
        return toSummary(savedCourse, actor);
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse updateDelivery(CurrentActor actor, UUID spaceId,
                                                   com.kizuna.features.classroom.dto.ClassroomDeliveryRequest request) {
        LearningSpace space = loadManageableSpace(actor, spaceId);
        String oldMode = space.getLearningMode();
        String oldLink = space.getMeetingLink();
        String oldLocation = space.getLocationDetails();
        applyDelivery(space, request == null ? null : request.learningMode(),
                request == null ? null : request.meetingLink(), request == null ? null : request.locationDetails());
        LearningSpace saved = spaceRepository.save(space);
        boolean changed = !Objects.equals(oldMode, saved.getLearningMode()) || !Objects.equals(oldLink, saved.getMeetingLink())
                || !Objects.equals(oldLocation, saved.getLocationDetails());
        if (changed && notificationEvents != null && saved.getLearner().getUser() != null) {
            String detail = "OFFLINE".equals(saved.getLearningMode())
                    ? "học trực tiếp tại " + saved.getLocationDetails()
                    : saved.getMeetingLink() == null ? "học online (gia sư sẽ gửi link phòng học)" : "học online, link phòng học: " + saved.getMeetingLink();
            // Mã sự kiện cố định theo lần đổi (hình thức cũ → mới), không dùng giờ hệ thống: xử lý lại không tạo thông báo trùng.
            String transition = Integer.toHexString(Objects.hash(oldMode, oldLink, oldLocation,
                    saved.getLearningMode(), saved.getMeetingLink(), saved.getLocationDetails()));
            notificationEvents.publish("classroom:" + saved.getSpaceId() + ":delivery:" + transition, "CONNECTION",
                    "Lớp học cập nhật hình thức học",
                    "Lớp \"" + saved.getTitle() + "\" chuyển sang " + detail + ".",
                    "/learner/connections", List.of(saved.getLearner().getUser().getUserId()));
        }
        return toSummary(saved, actor);
    }

    /**
     * Gán hình thức học cho lớp. Trống = ONLINE. Lớp online: link (nếu có) phải là http(s), tối đa 500 ký tự,
     * địa điểm bị bỏ. Lớp trực tiếp: bắt buộc địa điểm (tối đa 500 ký tự), link bị bỏ.
     */
    static void applyDelivery(LearningSpace space, String rawMode, String rawLink, String rawLocation) {
        String mode = rawMode == null || rawMode.isBlank() ? "ONLINE" : rawMode.strip().toUpperCase(java.util.Locale.ROOT);
        if (!mode.equals("ONLINE") && !mode.equals("OFFLINE")) {
            throw ClassroomException.field("learningMode", "Hình thức học không hợp lệ.");
        }
        String link = rawLink == null || rawLink.isBlank() ? null : rawLink.strip();
        String location = rawLocation == null || rawLocation.isBlank() ? null : rawLocation.strip();
        if (mode.equals("ONLINE")) {
            if (link != null && (!link.matches("(?i)https?://\\S+") || link.length() > 500)) {
                throw ClassroomException.field("meetingLink", "Link phòng học phải bắt đầu bằng http:// hoặc https:// và tối đa 500 ký tự.");
            }
            location = null;
        } else {
            if (location == null) {
                throw ClassroomException.field("locationDetails", "Vui lòng nhập địa điểm học cho lớp học trực tiếp.");
            }
            if (location.length() > 500) {
                throw ClassroomException.field("locationDetails", "Địa điểm học tối đa 500 ký tự.");
            }
            link = null;
        }
        space.setLearningMode(mode);
        space.setMeetingLink(link);
        space.setLocationDetails(location);
    }

    @Override
    @Transactional(readOnly = true)
    public LearningSpace loadAccessibleSpace(CurrentActor actor, UUID spaceId) {
        LearningSpace space = spaceRepository.findWithParticipantsBySpaceId(spaceId)
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy lớp học."));
        if (!isTutorOf(actor, space) && !isLearnerOf(actor, space)) {
            throw ClassroomException.forbidden("Bạn không có quyền truy cập lớp học này.");
        }
        return space;
    }

    @Override
    @Transactional(readOnly = true)
    public LearningSpace loadManageableSpace(CurrentActor actor, UUID spaceId) {
        LearningSpace space = loadAccessibleSpace(actor, spaceId);
        if (!isTutorOf(actor, space)) {
            throw ClassroomException.forbidden("Chỉ gia sư của lớp mới được thay đổi nội dung lớp học.");
        }
        if (space.getStatus() != LearningSpaceStatus.ACTIVE) {
            throw ClassroomException.conflict("Lớp học không còn hoạt động nên không thể thay đổi nội dung.");
        }
        return space;
    }

    @Override
    @Transactional(readOnly = true)
    public LearningSpace loadGradableSpace(CurrentActor actor, UUID spaceId) {
        LearningSpace space = loadAccessibleSpace(actor, spaceId);
        if (!isTutorOf(actor, space)) {
            throw ClassroomException.forbidden("Chỉ gia sư của lớp mới được chấm điểm.");
        }
        if (isGradeLocked(space)) {
            throw ClassroomException.conflict("Lớp học không còn hoạt động nên không thể chấm điểm.");
        }
        return space;
    }

    @Override
    public boolean isGradeLocked(LearningSpace space) {
        // Gia sư hết gói hội viên đã bị chặn ở CurrentUserResolver nên ở đây chỉ xét trạng thái lớp
        return space.getStatus() != LearningSpaceStatus.ACTIVE && space.getStatus() != LearningSpaceStatus.COMPLETED;
    }

    @Override
    public boolean isReadOnly(LearningSpace space) {
        // Chỉ xét trạng thái lớp. Gia sư hết gói hội viên bị chặn ở CurrentUserResolver; học viên KHÔNG bị khóa vì lỗi của
        // gia sư: vẫn xem tài liệu, nộp bài, làm đề đã giao tới khi lớp kết thúc (bài chờ gia sư gia hạn rồi chấm).
        return space.getStatus() != LearningSpaceStatus.ACTIVE;
    }

    private ClassroomSummaryResponse toSummary(LearningSpace space, CurrentActor actor) {
        return toSummary(space, actor, space.getSpaceId() == null ? null
                : calendar.progress(space, LocalDateTime.now(clock)));
    }

    private ClassroomSummaryResponse toSummary(LearningSpace space, CurrentActor actor, ClassSessionCalendar.Progress progress) {
        boolean saved = space.getSpaceId() != null;
        return toSummary(space, actor, progress,
                saved ? materialRepository.countBySpace_SpaceId(space.getSpaceId()) : 0,
                saved ? scheduleRepository.findBySpace_SpaceIdOrderByDayOfWeekAscStartTimeAsc(space.getSpaceId())
                        .stream().map(ClassScheduleResponse::of).toList() : List.of());
    }

    private ClassroomSummaryResponse toSummary(LearningSpace space, CurrentActor actor, ClassSessionCalendar.Progress progress,
                                               long materialCount, List<ClassScheduleResponse> schedules) {
        boolean tutorInactive = !tutorHasMembership(space);
        // Phía gia sư: hết gói thì lớp chỉ xem (không quản lý được); phía học viên chỉ chỉ xem khi lớp không còn hoạt động
        boolean readOnly = isReadOnly(space) || (tutorInactive && isTutorOf(actor, space));
        User tutorUser = space.getTutor().getUser();
        User learnerUser = space.getLearner().getUser();
        return ClassroomSummaryResponse.builder()
                .spaceId(space.getSpaceId())
                .title(space.getTitle())
                .status(space.getStatus())
                .tutorId(space.getTutor().getTutorId())
                .tutorName(tutorUser != null ? tutorUser.getFullName() : null)
                .learnerId(space.getLearner().getLearnerId())
                .learnerName(learnerUser != null ? learnerUser.getFullName() : null)
                .createdAt(space.getCreatedAt())
                .readOnly(readOnly)
                .tutorInactive(tutorInactive && space.getStatus() == LearningSpaceStatus.ACTIVE)
                .canManage(!readOnly && isTutorOf(actor, space))
                .materialCount(materialCount)
                .schedules(schedules)
                .courseStartDate(ClassSessionCalendar.startDateOf(space))
                .totalSessions(space.getTotalSessions())
                .startedSessions(progress == null ? 0 : progress.startedSessions())
                .courseEndDate(progress == null ? null : progress.endDate())
                .learningMode(space.getLearningMode())
                .meetingLink(space.getMeetingLink())
                .locationDetails(space.getLocationDetails())
                .statusNote(space.getStatusNote())
                .confirmDeadline(space.getStatus() == LearningSpaceStatus.PENDING_CONFIRM && space.getCreatedAt() != null
                        ? space.getCreatedAt().plusHours(CONFIRM_HOURS) : null)
                .build();
    }

    private static Tutor requireTutor(CurrentActor actor) {
        if (!actor.isTutor()) {
            throw ClassroomException.forbidden("Chức năng này chỉ dành cho gia sư.");
        }
        return actor.tutor();
    }

    private static boolean isTutorOf(CurrentActor actor, LearningSpace space) {
        return actor.isTutor() && Objects.equals(actor.tutor().getTutorId(), space.getTutor().getTutorId());
    }

    private static boolean isLearnerOf(CurrentActor actor, LearningSpace space) {
        return actor.isLearner() && Objects.equals(actor.learner().getLearnerId(), space.getLearner().getLearnerId());
    }

    /** Ngày bắt đầu khóa: bắt buộc, từ hôm nay trở đi và không quá 1 năm tới. */
    static LocalDate validateStartDate(LocalDate startDate, LocalDate today) {
        if (startDate == null) {
            throw ClassroomException.field("startDate", "Vui lòng chọn ngày bắt đầu khóa học.");
        }
        if (startDate.isBefore(today)) {
            throw ClassroomException.field("startDate", "Ngày bắt đầu khóa học phải từ hôm nay (" + today.format(DD_MM_YYYY) + ") trở đi.");
        }
        if (startDate.isAfter(today.plusYears(1))) {
            throw ClassroomException.field("startDate", "Ngày bắt đầu khóa học không được quá 1 năm kể từ hôm nay.");
        }
        return startDate;
    }

    /**
     * Tổng số buổi: bắt buộc, tối đa 500 và không nhỏ hơn số buổi tối thiểu =
     * max(số buổi đã học, số buổi trong một tuần của lịch hằng tuần).
     */
    static int validateTotalSessions(Integer total, int started, int weeklySlots) {
        if (total == null) {
            throw ClassroomException.field("totalSessions", "Vui lòng nhập tổng số buổi của khóa học.");
        }
        if (total > MAX_TOTAL_SESSIONS) {
            throw ClassroomException.field("totalSessions", "Mỗi khóa học có tối đa " + MAX_TOTAL_SESSIONS + " buổi.");
        }
        int min = Math.max(1, Math.max(started, weeklySlots));
        if (total < min) {
            String reason = started >= weeklySlots && started > 0
                    ? "Khóa học đã học " + started + " buổi"
                    : "Lịch học có " + weeklySlots + " buổi mỗi tuần";
            throw ClassroomException.field("totalSessions", min > 1
                    ? reason + " nên tổng số buổi cần từ " + min + " buổi trở lên."
                    : "Khóa học cần có ít nhất 1 buổi.");
        }
        return total;
    }

    static String normalizeTitle(String raw) {
        String title = raw == null ? "" : raw.strip();
        if (title.isEmpty()) {
            throw ClassroomException.field("title", "Vui lòng nhập tên lớp học.");
        }
        if (title.length() > TITLE_MAX) {
            throw ClassroomException.field("title", "Tên lớp học tối đa " + TITLE_MAX + " ký tự.");
        }
        return title;
    }
}
