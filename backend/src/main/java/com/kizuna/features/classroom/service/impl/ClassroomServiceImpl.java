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
import com.kizuna.features.classroom.dto.TutorReviewsResponse;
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
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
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
    static final List<LearningSpaceStatus> OPEN_STATUSES = List.of(LearningSpaceStatus.ACTIVE, LearningSpaceStatus.PENDING_CONFIRM);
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

    /**
     * Đề nghị đổi hình thức học chờ học viên đồng ý (migration 042). Null khi unit test dựng tay → đổi hình thức áp dụng ngay
     * như trước.
     */
    private com.kizuna.features.classroom.repository.ClassDeliveryRequestRepository deliveryRequests;

    @Autowired
    public void setDeliveryRequestRepository(com.kizuna.features.classroom.repository.ClassDeliveryRequestRepository deliveryRequests) {
        this.deliveryRequests = deliveryRequests;
    }

    private static String modeLabel(String mode) {
        return "OFFLINE".equals(mode) ? "học trực tiếp" : "học online";
    }

    /**
     * Hình thức học khi tạo lớp: form điền sẵn theo yêu cầu kết nối nhưng gia sư được đổi (học viên vẫn phải xác nhận lớp,
     * chỗ nào khác yêu cầu kết nối thì học viên thấy rõ khi xác nhận). Không gửi hình thức = theo yêu cầu kết nối (không có = online).
     * Trả về [mode, location]; lớp trực tiếp để trống địa điểm thì lấy địa điểm học viên ghi khi kết nối.
     */
    private String[] resolveCreateDelivery(UUID tutorId, UUID learnerId, String rawMode, String rawLocation) {
        String requested = rawMode == null || rawMode.isBlank() ? null : rawMode.strip().toUpperCase(java.util.Locale.ROOT);
        if (requested != null && !requested.equals("ONLINE") && !requested.equals("OFFLINE")) {
            throw ClassroomException.field("learningMode", "Hình thức học không hợp lệ.");
        }
        Object[] accepted = spaceRepository.findAcceptedConnectionDelivery(tutorId, learnerId)
                .stream().findFirst().orElse(null);
        String chosen = accepted == null || accepted[0] == null || ((String) accepted[0]).isBlank() ? null
                : ((String) accepted[0]).strip().toUpperCase(java.util.Locale.ROOT);
        String mode = requested != null ? requested : chosen != null ? chosen : "ONLINE";
        String location = rawLocation;
        if (mode.equals("OFFLINE") && "OFFLINE".equals(chosen) && (location == null || location.isBlank())) {
            location = (String) accepted[1];
        }
        return new String[]{mode, location};
    }

    /** Học viên có chừng này giờ để trả lời đề nghị chuyển sang học trực tiếp / đổi địa điểm. */
    public static final int DELIVERY_REPLY_HOURS = 24;
    /** Gia sư còn thấy kết quả "học viên từ chối / không trả lời" trong chừng này ngày. */
    static final int DELIVERY_RESULT_DAYS = 7;
    private static final DateTimeFormatter HH_MM_DD_MM = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy");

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
        closeExpiredOf(spaces);
        List<ClassSessionCalendar.SpaceData> data = calendar.load(spaces);
        java.util.Map<UUID, ClassSessionCalendar.Progress> progress =
                ClassSessionCalendar.progressOf(data, LocalDateTime.now(clock));
        // Lớp đã học xong buổi cuối → "Đã hoàn thành" (tính khi truy cập)
        calendar.completeFinished(spaces, progress);
        // Lịch hằng tuần và số tài liệu lấy một lần cho mọi lớp (không truy vấn riêng từng lớp)
        Map<UUID, List<ClassScheduleResponse>> slots = activeSlotsOf(data);
        Map<UUID, Long> materialCounts = materialCountsOf(spaces);
        Map<UUID, com.kizuna.features.classroom.entity.ClassDeliveryRequest> latestRequests = latestDeliveryRequestsOf(spaces);
        // Gói hội viên hỏi MỘT lần cho mỗi gia sư (danh sách của gia sư chỉ có một gia sư), không hỏi lại theo từng lớp
        Map<UUID, Boolean> tutorActive = new HashMap<>();
        java.util.function.Predicate<LearningSpace> activeOf = sp -> sp.getTutor() == null
                || tutorActive.computeIfAbsent(sp.getTutor().getTutorId(), id -> tutorHasMembership(sp));
        // Lớp đang hoạt động / chờ xác nhận lên trước, lớp đã kết thúc xuống cuối (giữ thứ tự mới nhất trong từng nhóm)
        return spaces.stream()
                .sorted(Comparator.comparing((LearningSpace sp) -> !OPEN_STATUSES.contains(sp.getStatus())))
                .map(space -> toSummary(space, actor, progress.get(space.getSpaceId()),
                        materialCounts.getOrDefault(space.getSpaceId(), 0L),
                        slots.getOrDefault(space.getSpaceId(), List.of()), latestRequests.get(space.getSpaceId()),
                        activeOf.test(space)))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<LearningSpace> openedSpaces(CurrentActor actor) {
        List<LearningSpace> spaces = actor.isTutor()
                ? spaceRepository.findByTutor_TutorIdOrderByCreatedAtDesc(actor.tutor().getTutorId())
                : spaceRepository.findByLearner_LearnerIdOrderByCreatedAtDesc(actor.learner().getLearnerId());
        return spaces.stream()
                .filter(sp -> sp.getStatus() == LearningSpaceStatus.ACTIVE || sp.getStatus() == LearningSpaceStatus.COMPLETED)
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
        // Lớp đã học xong / quá hạn xác nhận không còn chặn việc mở lớp mới với học viên đó
        List<LearningSpace> tutorSpaces = completeFinishedOfTutor(tutor.getTutorId());
        List<UUID> ids = new java.util.ArrayList<>(spaceRepository.findEligibleLearnerIds(tutor.getTutorId()));
        // Học viên đã báo không muốn học nữa (chưa kết nối lại) → không hiện trong danh sách tạo lớp
        ids.removeAll(stoppedLearners(tutor.getTutorId(), tutorSpaces, ids));
        if (ids.isEmpty()) return List.of();
        // Lớp gần nhất với học viên đã đóng do quá hạn xác nhận → form tạo lớp nhắc gia sư liên hệ trước khi tạo lại
        Map<UUID, OffsetDateTime> expiredAt = new HashMap<>();
        Map<UUID, Boolean> seen = new HashMap<>();
        for (LearningSpace sp : tutorSpaces) {
            if (sp.getLearner() == null || seen.putIfAbsent(sp.getLearner().getLearnerId(), true) != null) continue;
            if (sp.getStatus() == LearningSpaceStatus.CLOSED && UNCONFIRMED_NOTE.equals(sp.getStatusNote())) {
                expiredAt.put(sp.getLearner().getLearnerId(), sp.getUpdatedAt() != null ? sp.getUpdatedAt()
                        : sp.getCreatedAt() == null ? null : sp.getCreatedAt().plusHours(CONFIRM_HOURS));
            }
        }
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
                    String mode = delivery == null || delivery[0] == null || ((String) delivery[0]).isBlank() ? null
                            : ((String) delivery[0]).strip().toUpperCase(java.util.Locale.ROOT);
                    return new EligibleLearnerResponse(learner.getLearnerId(), u.getFullName(), u.getEmail(), u.getAvatarUrl(),
                            mode,
                            delivery == null ? null : (String) delivery[1],
                            chosen.getOrDefault(String.valueOf(learner.getLearnerId()), List.of()),
                            List.of("ONLINE", "OFFLINE"),
                            expiredAt.get(learner.getLearnerId()));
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
        List<LearningSpace> tutorSpaces = completeFinishedOfTutor(tutor.getTutorId());
        if (stoppedLearners(tutor.getTutorId(), tutorSpaces, List.of(learner.getLearnerId())).contains(learner.getLearnerId())) {
            throw ClassroomException.conflict("Học viên đã báo không muốn tiếp tục học với bạn. "
                    + "Học viên cần gửi yêu cầu kết nối mới thì bạn mới tạo lớp được.");
        }
        if (spaceRepository.existsByTutor_TutorIdAndLearner_LearnerIdAndStatusIn(
                tutor.getTutorId(), learner.getLearnerId(), OPEN_STATUSES)) {
            if (spaceRepository.existsByTutor_TutorIdAndLearner_LearnerIdAndStatusIn(
                    tutor.getTutorId(), learner.getLearnerId(), List.of(LearningSpaceStatus.PENDING_CONFIRM))) {
                throw ClassroomException.conflict("Học viên này đang có một lớp chờ xác nhận với bạn. "
                        + "Hãy chờ học viên phản hồi hoặc hủy lớp đó trước khi tạo lớp mới.");
            }
            throw ClassroomException.conflict("Học viên này đã có lớp học đang hoạt động với bạn.");
        }
        scheduleRules.ensureNoConflict(tutor.getTutorId(), learner.getLearnerId(), null, null, startDate, slots);

        // Lịch học, hình thức học: điền sẵn theo yêu cầu kết nối, gia sư được đổi; học viên thấy chỗ khác khi xác nhận
        String[] delivery = resolveCreateDelivery(tutor.getTutorId(), learner.getLearnerId(),
                request.learningMode(), request.locationDetails());
        String mode = delivery[0];
        String location = delivery[1];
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
        requireOnlineLink(space);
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

    /** Cột giờ kết thúc (row[3]) của findAcceptedConnectionSlots; null với yêu cầu cũ hoặc truy vấn thiếu cột. */
    private static String endOf(Object[] row) {
        return row.length > 3 && row[3] != null ? (String) row[3] : null;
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
                        + ". " + changesSentence(connectionChanges(space, slots.stream()
                                .map(sl -> new int[]{sl.dayOfWeek(), sl.startTime().toSecondOfDay(), sl.endTime().toSecondOfDay()}).toList()))
                        + "Hãy xác nhận hoặc từ chối trong " + CONFIRM_HOURS + " giờ.",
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
    public ClassroomSummaryResponse decline(CurrentActor actor, UUID spaceId, String rawReason, String rawType) {
        boolean stop = rawType != null && rawType.strip().equalsIgnoreCase("STOP");
        if (rawType != null && !rawType.isBlank() && !stop && !rawType.strip().equalsIgnoreCase("ADJUST")) {
            throw ClassroomException.field("type", "Kiểu từ chối không hợp lệ.");
        }
        String reason = rawReason == null ? "" : rawReason.strip();
        if (!stop && reason.isEmpty()) {
            throw ClassroomException.field("reason", "Vui lòng nhập lý do từ chối để gia sư điều chỉnh lớp học.");
        }
        if (reason.length() > 1000) {
            throw ClassroomException.field("reason", "Lý do tối đa 1000 ký tự.");
        }
        LearningSpace space = loadPendingOfLearner(actor, spaceId);
        space.setStatus(LearningSpaceStatus.CLOSED);
        space.setStatusNote(stop ? STOPPED_NOTE + (reason.isEmpty() ? "" : ". Lý do: " + reason) : reason);
        LearningSpace saved = spaceRepository.save(space);
        // Không học nữa: hủy luôn kết nối đã chấp nhận gần nhất (không còn giữ ca, không hiện "đang học")
        boolean ended = stop && spaceRepository.cancelLatestAcceptedConnection(
                saved.getTutor().getTutorId(), saved.getLearner().getLearnerId(),
                reason.isEmpty() ? STOPPED_NOTE : reason) > 0;
        if (stop) {
            notifyTutor(saved, "declined", "Học viên không muốn tiếp tục học",
                    learnerName(saved) + " đã từ chối lớp \"" + saved.getTitle() + "\" và không muốn tiếp tục học với bạn."
                            + (reason.isEmpty() ? "" : " Lý do: " + reason + ".")
                            + (ended ? " Kết nối giữa bạn và học viên đã được hủy." : "")
                            + " Học viên sẽ gửi yêu cầu kết nối mới nếu muốn học lại.");
        } else {
            notifyTutor(saved, "declined", "Học viên từ chối lớp học",
                    learnerName(saved) + " từ chối lớp \"" + saved.getTitle() + "\". Lý do: " + reason
                            + " Bạn có thể tạo lại lớp theo mong muốn của học viên (lịch học, số buổi, ngày bắt đầu, hình thức học).");
        }
        return toSummary(saved, actor);
    }

    /** Ghi chú (đầu câu) của lớp học viên từ chối vì không muốn học với gia sư này nữa. */
    public static final String STOPPED_NOTE = "Học viên không muốn tiếp tục học";

    /**
     * Học viên có lớp gần nhất với gia sư bị từ chối kiểu "không muốn học nữa" và chưa có kết nối nào được chấp nhận
     * sau đó → không được tạo lớp. tutorSpaces: mọi lớp của gia sư, mới nhất trước.
     */
    private java.util.Set<UUID> stoppedLearners(UUID tutorId, List<LearningSpace> tutorSpaces, java.util.Collection<UUID> learnerIds) {
        Map<UUID, OffsetDateTime> stoppedAt = new HashMap<>();
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (LearningSpace sp : tutorSpaces) {
            if (sp.getLearner() == null || !learnerIds.contains(sp.getLearner().getLearnerId())
                    || !seen.add(sp.getLearner().getLearnerId())) continue;
            if (sp.getStatus() == LearningSpaceStatus.CLOSED && sp.getStatusNote() != null
                    && sp.getStatusNote().startsWith(STOPPED_NOTE)) {
                stoppedAt.put(sp.getLearner().getLearnerId(), sp.getUpdatedAt() != null ? sp.getUpdatedAt() : sp.getCreatedAt());
            }
        }
        if (stoppedAt.isEmpty()) return java.util.Set.of();
        Map<UUID, java.time.Instant> accepted = new HashMap<>();
        List<Object[]> rows = spaceRepository.findLatestAcceptedAt(tutorId, stoppedAt.keySet());
        if (rows != null) {
            for (Object[] row : rows) {
                java.time.Instant at = toInstant(row[1]);
                if (at != null) accepted.put(UUID.fromString(String.valueOf(row[0])), at);
            }
        }
        java.util.Set<UUID> result = new java.util.HashSet<>();
        stoppedAt.forEach((learnerId, at) -> {
            java.time.Instant again = accepted.get(learnerId);
            if (again == null || at == null || !again.isAfter(at.toInstant())) result.add(learnerId);
        });
        return result;
    }

    /** Giá trị thời gian của truy vấn native (Instant / OffsetDateTime / Timestamp tùy driver). */
    private static java.time.Instant toInstant(Object value) {
        if (value instanceof java.time.Instant i) return i;
        if (value instanceof OffsetDateTime o) return o.toInstant();
        if (value instanceof java.time.ZonedDateTime z) return z.toInstant();
        if (value instanceof java.util.Date d) return d.toInstant();
        if (value instanceof LocalDateTime l) return l.atZone(ClassScheduleRules.VN_ZONE).toInstant();
        return null;
    }

    @Override
    @Transactional
    public void review(CurrentActor actor, UUID spaceId, Integer rating, String rawComment) {
        if (rating == null || rating < 1 || rating > 5) {
            throw ClassroomException.field("rating", "Vui lòng chọn số sao từ 1 đến 5.");
        }
        String comment = rawComment == null || rawComment.isBlank() ? null : rawComment.strip();
        if (comment != null && comment.length() > 1000) {
            throw ClassroomException.field("comment", "Nhận xét tối đa 1000 ký tự.");
        }
        LearningSpace space = loadAccessibleSpace(actor, spaceId);
        if (!isLearnerOf(actor, space)) {
            throw ClassroomException.forbidden("Chỉ học viên của lớp mới được đánh giá gia sư.");
        }
        if (space.getStatus() != LearningSpaceStatus.COMPLETED) {
            throw ClassroomException.conflict("Bạn chỉ có thể đánh giá gia sư sau khi khóa học kết thúc.");
        }
        // Mỗi học viên 1 đánh giá / gia sư: đánh giá lại (từ lớp nào cũng vậy) thì sửa đánh giá cũ
        UUID tutorId = space.getTutor().getTutorId();
        spaceRepository.upsertReview(space.getLearner().getLearnerId(), tutorId, spaceId, rating, comment);
        spaceRepository.refreshTutorRating(tutorId);
        if (notificationEvents != null && space.getTutor().getUser() != null) {
            // Mã theo nội dung: bấm gửi lặp lại không tạo thông báo trùng; sửa sao/nhận xét thì gia sư nhận thông báo mới.
            String key = "review:" + space.getLearner().getLearnerId() + ":" + tutorId + ":" + rating + ":" + Objects.hashCode(comment);
            notificationEvents.publish(key, "CONNECTION",
                    learnerName(space) + " đã đánh giá bạn " + rating + " sao",
                    "Lớp \"" + space.getTitle() + "\"" + (comment != null ? ": " + comment : "."),
                    "/tutor/dashboard#reviewsSection", List.of(space.getTutor().getUser().getUserId()));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public TutorReviewsResponse myReviews(CurrentActor actor) {
        Tutor tutor = requireTutor(actor);
        List<TutorReviewsResponse.Item> items = spaceRepository.findReviewsOfTutor(tutor.getTutorId()).stream()
                .map(r -> new TutorReviewsResponse.Item((String) r[0], (String) r[1], (String) r[2],
                        (java.math.BigDecimal) r[3], (String) r[4], toInstant(r[5])))
                .toList();
        java.math.BigDecimal avg = items.isEmpty() ? null : items.stream()
                .map(TutorReviewsResponse.Item::rating).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add)
                .divide(java.math.BigDecimal.valueOf(items.size()), 1, java.math.RoundingMode.HALF_UP);
        return new TutorReviewsResponse(avg, items.size(), items);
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
        stale.forEach(this::expireUnconfirmed);
        return stale.size();
    }

    @Override
    public LocalDate courseEndDate(LearningSpace space) {
        if (space == null || space.getTotalSessions() == null) return null;
        return calendar.progress(space, LocalDateTime.now(clock)).endDate();
    }

    @Override
    @Transactional
    public int completeFinishedClasses() {
        List<LearningSpace> active = spaceRepository.findByStatusAndTotalSessionsIsNotNull(LearningSpaceStatus.ACTIVE);
        if (active == null || active.isEmpty()) return 0;
        return calendar.completeFinished(active, LocalDateTime.now(clock));
    }

    /** Ghi chú của lớp tự đóng vì học viên không xác nhận kịp (dùng để nhận ra lớp quá hạn). */
    public static final String UNCONFIRMED_NOTE = "Học viên chưa xác nhận trong " + CONFIRM_HOURS + " giờ";

    private boolean isConfirmExpired(LearningSpace space) {
        return space.getStatus() == LearningSpaceStatus.PENDING_CONFIRM && space.getCreatedAt() != null
                && space.getCreatedAt().isBefore(OffsetDateTime.now(clock).minusHours(CONFIRM_HOURS));
    }

    /** Lớp chờ xác nhận quá hạn → "Đã đóng" và báo cả gia sư lẫn học viên (mỗi lớp một lần vì chỉ đóng từ PENDING_CONFIRM). */
    private void expireUnconfirmed(LearningSpace space) {
        space.setStatus(LearningSpaceStatus.CLOSED);
        space.setStatusNote(UNCONFIRMED_NOTE);
        spaceRepository.save(space);
        notifyTutor(space, "expired", "Lớp học chưa được học viên xác nhận",
                learnerName(space) + " chưa xác nhận lớp \"" + space.getTitle() + "\" trong " + CONFIRM_HOURS
                        + " giờ nên lớp đã đóng. Bạn có thể liên hệ học viên và tạo lại lớp.");
        notifyLearner(space, "expired-learner", "Lớp học đã quá hạn xác nhận",
                "Bạn chưa xác nhận lớp \"" + space.getTitle() + "\" của gia sư " + tutorName(space) + " trong " + CONFIRM_HOURS
                        + " giờ nên lớp đã đóng. Nếu vẫn muốn học, hãy liên hệ gia sư để được tạo lại lớp.");
    }

    /**
     * Đóng ngay các lớp chờ xác nhận đã quá hạn khi có người mở trang (không chờ tác vụ nền 5 phút),
     * để không còn hiện nút Đồng ý / Từ chối cho lớp đã hết hạn.
     */
    private void closeExpiredOf(List<LearningSpace> spaces) {
        spaces.stream().filter(this::isConfirmExpired).toList().forEach(this::expireUnconfirmed);
    }

    private static String tutorName(LearningSpace space) {
        User u = space.getTutor() == null ? null : space.getTutor().getUser();
        return u != null && u.getFullName() != null ? u.getFullName() : "của bạn";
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
        closeExpiredOf(List.of(space));
        ClassSessionCalendar.Progress progress = calendar.progress(space, LocalDateTime.now(clock));
        calendar.completeFinished(List.of(space), java.util.Map.of(space.getSpaceId(), progress));
        return toSummary(space, actor, progress);
    }

    /**
     * Các lớp đang hoạt động của gia sư đã học xong buổi cuối → "Đã hoàn thành"; lớp chờ xác nhận quá hạn → "Đã đóng".
     * Trả về mọi lớp của gia sư (mới nhất trước).
     */
    private List<LearningSpace> completeFinishedOfTutor(UUID tutorId) {
        List<LearningSpace> spaces = spaceRepository.findByTutor_TutorIdOrderByCreatedAtDesc(tutorId);
        if (spaces == null) return List.of();
        closeExpiredOf(spaces);
        calendar.completeFinished(spaces, LocalDateTime.now(clock));
        return spaces;
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse rename(CurrentActor actor, UUID spaceId, String rawTitle) {
        LearningSpace space = loadManageableSpace(actor, spaceId);
        String oldTitle = space.getTitle();
        String newTitle = normalizeTitle(rawTitle);
        space.setTitle(newTitle);
        LearningSpace saved = spaceRepository.save(space);
        if (notifier != null && !Objects.equals(oldTitle, newTitle)) notifier.classRenamed(saved, oldTitle, newTitle);
        return toSummary(saved, actor);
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
            OffsetDateTime oldStartAt = currentStart.atStartOfDay(ClassScheduleRules.VN_ZONE).toOffsetDateTime();
            space.setCourseStartDate(newStart);
            OffsetDateTime activeFrom = ClassSessionCalendar.activeFromFor(space, OffsetDateTime.now(clock));
            // Lịch bắt đầu cùng khóa dời theo ngày bắt đầu mới; lịch đổi sau (đợi qua buổi dời / hủy riêng của lịch cũ)
            // giữ ngày áp dụng của nó, trừ khi ngày bắt đầu mới còn muộn hơn.
            OffsetDateTime nowTs = OffsetDateTime.now(clock);
            scheduleRepository.findBySpace_SpaceIdIn(List.of(space.getSpaceId())).stream()
                    .filter(slot -> slot.getActiveUntil() == null || slot.getActiveUntil().isAfter(nowTs))
                    .forEach(slot -> {
                        OffsetDateTime own = slot.getActiveFrom();
                        boolean laterSlot = own != null && own.isAfter(oldStartAt) && own.isAfter(activeFrom);
                        if (!laterSlot) slot.setActiveFrom(activeFrom);
                    });
        }
        Integer oldTotal = space.getTotalSessions();
        space.setTotalSessions(total);
        ensureKeptSessionsStayInCourse(space, newStart != null && !newStart.equals(currentStart), now);
        LearningSpace savedCourse = spaceRepository.save(space);
        if (notifier != null) notifier.courseChanged(savedCourse, currentStart, oldTotal, ClassSessionCalendar.startDateOf(savedCourse), savedCourse.getTotalSessions());
        return toSummary(savedCourse, actor);
    }

    /**
     * Sau khi đổi ngày bắt đầu / tổng số buổi: các buổi sắp tới đã dời hoặc buổi học thêm (học viên đã được báo)
     * phải còn nằm trong khóa, không được lặng lẽ biến mất. Nếu không thì báo gia sư buổi nào và cần làm gì.
     */
    private void ensureKeptSessionsStayInCourse(LearningSpace space, boolean startChanged, LocalDateTime now) {
        ClassSessionCalendar.SpaceData data = calendar.load(space);
        if (data == null) return;
        record Kept(UUID scheduleId, LocalDate originalDate, UUID extraId, LocalDate date, LocalTime start, LocalTime end,
                    boolean extra) {
            boolean matches(ClassSessionCalendar.Session s) {
                return extra ? Objects.equals(s.extraId(), extraId) : s.moved() && s.isOccurrence(scheduleId, originalDate);
            }
        }
        List<Kept> kept = new ArrayList<>();
        for (var e : data.extras()) {
            if (e.getSessionDate().atTime(e.getStartTime()).isAfter(now)) {
                kept.add(new Kept(null, null, e.getExtraId(), e.getSessionDate(), e.getStartTime(), e.getEndTime(), true));
            }
        }
        for (var c : data.changes()) {
            if (!c.isCancelled() && c.getNewDate() != null && c.getNewDate().atTime(c.getStartTime()).isAfter(now)) {
                kept.add(new Kept(c.getSchedule().getScheduleId(), c.getOriginalDate(), null, c.getNewDate(),
                        c.getStartTime(), c.getEndTime(), false));
            }
        }
        if (kept.isEmpty()) return;
        LocalDate last = kept.stream().map(Kept::date).max(Comparator.naturalOrder()).orElseThrow();
        List<ClassSessionCalendar.Session> sessions = ClassSessionCalendar.generate(data, last);
        LocalDate start = ClassSessionCalendar.startDateOf(space);
        for (Kept k : kept.stream().sorted(Comparator.comparing(Kept::date)).toList()) {
            if (sessions.stream().anyMatch(k::matches)) continue;
            String what = (k.extra() ? "Buổi học thêm " : "Buổi đã dời sang ")
                    + ClassScheduleRules.describe(k.date(), k.start(), k.end());
            boolean beforeStart = k.date().isBefore(start) || (!k.extra() && k.originalDate().isBefore(start));
            String fix;
            if (beforeStart) {
                fix = "Hãy chọn ngày bắt đầu không muộn hơn " + (k.extra() ? k.date() : earlier(k.date(), k.originalDate()))
                        .format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ", hoặc hủy / dời buổi đó trước.";
            } else {
                // Cần ít nhất bao nhiêu buổi để giữ được buổi này
                Integer total = space.getTotalSessions();
                space.setTotalSessions(null);
                int need = ClassSessionCalendar.generate(data, last).stream().filter(k::matches)
                        .mapToInt(ClassSessionCalendar.Session::number).findFirst().orElse(0);
                space.setTotalSessions(total);
                fix = (need > 0 ? "Hãy giữ tổng số buổi từ " + need + " buổi trở lên, hoặc hủy / dời buổi đó trước."
                        : "Hãy hủy / dời buổi đó trước.");
            }
            throw ClassroomException.field(startChanged ? "startDate" : "totalSessions",
                    what + " sẽ nằm ngoài khóa học sau thay đổi này. " + fix);
        }
    }

    private static LocalDate earlier(LocalDate a, LocalDate b) {
        return b != null && b.isBefore(a) ? b : a;
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse updateDelivery(CurrentActor actor, UUID spaceId,
                                                   com.kizuna.features.classroom.dto.ClassroomDeliveryRequest request) {
        if (deliveryRequests != null) spaceRepository.lockById(spaceId);
        LearningSpace space = loadManageableSpace(actor, spaceId);
        // Kiểm tra, chuẩn hóa trên bản nháp trước: lớp chưa đổi gì nếu phải chờ học viên đồng ý
        LearningSpace draft = new LearningSpace();
        applyDelivery(draft, request == null ? null : request.learningMode(),
                request == null ? null : request.meetingLink(), request == null ? null : request.locationDetails());
        requireOnlineLink(draft);
        com.kizuna.features.classroom.entity.ClassDeliveryRequest pending = livePendingRequest(space);
        boolean wasOffline = "OFFLINE".equals(space.getLearningMode());
        boolean toOffline = "OFFLINE".equals(draft.getLearningMode());
        boolean modeChanged = toOffline != wasOffline;
        boolean same = !modeChanged && (toOffline
                ? Objects.equals(draft.getLocationDetails(), space.getLocationDetails())
                : Objects.equals(draft.getMeetingLink(), space.getMeetingLink()));
        if (same) return toSummary(space, actor);
        if (deliveryRequests != null && (modeChanged || toOffline)) {
            // Đổi online ↔ trực tiếp hoặc đổi địa điểm: học viên phải đồng ý, lớp giữ hình thức cũ trong lúc chờ.
            // Không phụ thuộc bài đăng: lớp là thỏa thuận riêng giữa gia sư và học viên.
            return proposeDelivery(actor, space, draft, pending);
        }
        // Còn lại: lớp đang online, chỉ đổi link → áp dụng ngay, báo học viên (đề nghị đang chờ, nếu có, vẫn giữ)
        String oldMode = space.getLearningMode();
        String oldLink = space.getMeetingLink();
        String oldLocation = space.getLocationDetails();
        space.setLearningMode(draft.getLearningMode());
        space.setMeetingLink(draft.getMeetingLink());
        space.setLocationDetails(draft.getLocationDetails());
        LearningSpace saved = spaceRepository.save(space);
        boolean changed = !Objects.equals(oldMode, saved.getLearningMode()) || !Objects.equals(oldLink, saved.getMeetingLink())
                || !Objects.equals(oldLocation, saved.getLocationDetails());
        if (changed && notificationEvents != null && saved.getLearner().getUser() != null) {
            String[] message = deliveryMessage(saved, !Objects.equals(oldMode == null ? "ONLINE" : oldMode, saved.getLearningMode()));
            // Mỗi lần đổi một mã riêng: đổi qua lại A → B → A → B học viên vẫn nhận đủ thông báo (mã theo nội dung sẽ bị coi là trùng).
            String transition = UUID.randomUUID().toString();
            notificationEvents.publish("classroom:" + saved.getSpaceId() + ":delivery:" + transition, "CONNECTION",
                    message[0],
                    message[1],
                    LEARNER_CLASSES_PATH, List.of(saved.getLearner().getUser().getUserId()));
        }
        return toSummary(saved, actor);
    }

    /** Gia sư tạo lớp / sửa hình thức học: lớp online bắt buộc có link phòng học (không được để trống hay xóa trắng). */
    private static void requireOnlineLink(LearningSpace space) {
        if (!"OFFLINE".equals(space.getLearningMode()) && space.getMeetingLink() == null) {
            throw ClassroomException.field("meetingLink", "Vui lòng nhập link phòng học cho lớp học online.");
        }
    }

    /** Đề nghị đổi hình thức nói bằng lời: "chuyển sang học online, link phòng học: …" / "đổi địa điểm học sang …". */
    private static String proposalText(LearningSpace space, com.kizuna.features.classroom.entity.ClassDeliveryRequest r) {
        if ("OFFLINE".equals(r.getLearningMode())) {
            return "OFFLINE".equals(space.getLearningMode())
                    ? "đổi địa điểm học sang " + r.getLocationDetails()
                    : "chuyển sang học trực tiếp tại " + r.getLocationDetails();
        }
        return "chuyển sang học online" + (r.getMeetingLink() == null ? "" : ", link phòng học: " + r.getMeetingLink());
    }

    /**
     * Lớp chờ xác nhận khác yêu cầu kết nối (được nhận gần nhất) ở đâu: lịch học, hình thức học, địa điểm. Rỗng nếu giống
     * hoặc kết nối kiểu cũ không có dữ liệu. slots: [thứ (1 = Thứ Hai), giây bắt đầu, giây kết thúc].
     */
    private List<com.kizuna.features.classroom.dto.ConnectionChange> connectionChanges(LearningSpace space, List<int[]> slots) {
        if (space.getTutor() == null || space.getLearner() == null) return List.of();
        UUID tutorId = space.getTutor().getTutorId();
        UUID learnerId = space.getLearner().getLearnerId();
        List<com.kizuna.features.classroom.dto.ConnectionChange> changes = new java.util.ArrayList<>();
        java.util.TreeMap<String, String> chosen = new java.util.TreeMap<>();
        java.util.TreeMap<String, String> chosenText = new java.util.TreeMap<>();
        for (Object[] row : spaceRepository.findAcceptedConnectionSlots(tutorId, List.of(learnerId))) {
            int day = ((Number) row[1]).intValue();
            String start = (String) row[2];
            String end = endOf(row);
            String key = day + " " + start;
            chosen.put(key, end == null ? "" : end);
            chosenText.put(key, ClassScheduleRules.dayLabel(day) + " " + start + (end == null ? "" : "–" + end));
        }
        if (!chosen.isEmpty()) {
            java.util.TreeMap<String, String> actual = new java.util.TreeMap<>();
            java.util.TreeMap<String, String> actualText = new java.util.TreeMap<>();
            for (int[] sl : slots) {
                String start = LocalTime.ofSecondOfDay(sl[1]).toString();
                String end = LocalTime.ofSecondOfDay(sl[2]).toString();
                actual.put(sl[0] + " " + start, end);
                actualText.put(sl[0] + " " + start, ClassScheduleRules.dayLabel(sl[0]) + " " + start + "–" + end);
            }
            boolean same = chosen.keySet().equals(actual.keySet())
                    && chosen.entrySet().stream().allMatch(e -> e.getValue().isEmpty() || e.getValue().equals(actual.get(e.getKey())));
            if (!same) {
                changes.add(new com.kizuna.features.classroom.dto.ConnectionChange("Lịch học",
                        List.copyOf(chosenText.values()), List.copyOf(actualText.values())));
            }
        }
        Object[] accepted = spaceRepository.findAcceptedConnectionDelivery(tutorId, learnerId).stream().findFirst().orElse(null);
        String chosenMode = accepted == null || accepted[0] == null || ((String) accepted[0]).isBlank() ? null
                : ((String) accepted[0]).strip().toUpperCase(java.util.Locale.ROOT);
        String mode = "OFFLINE".equals(space.getLearningMode()) ? "OFFLINE" : "ONLINE";
        if (chosenMode != null && !chosenMode.equals(mode)) {
            changes.add(new com.kizuna.features.classroom.dto.ConnectionChange("Hình thức học",
                    List.of(capitalized(modeLabel(chosenMode))),
                    List.of(capitalized(modeLabel(mode)) + (mode.equals("OFFLINE") ? " tại " + space.getLocationDetails() : ""))));
        } else if ("OFFLINE".equals(chosenMode) && accepted[1] != null && !((String) accepted[1]).isBlank()
                && !((String) accepted[1]).strip().equals(space.getLocationDetails())) {
            changes.add(new com.kizuna.features.classroom.dto.ConnectionChange("Địa điểm học",
                    List.of(((String) accepted[1]).strip()), List.of(space.getLocationDetails())));
        }
        return changes;
    }

    /** Câu thêm vào thông báo tạo lớp khi lớp khác yêu cầu kết nối; "" nếu giống. */
    private static String changesSentence(List<com.kizuna.features.classroom.dto.ConnectionChange> changes) {
        return changes.isEmpty() ? "" : "Lưu ý, lớp khác với yêu cầu kết nối của bạn: "
                + String.join(" ", changes.stream().map(com.kizuna.features.classroom.dto.ConnectionChange::sentence).toList()) + " ";
    }

    private static String capitalized(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /**
     * Tiêu đề + nội dung thông báo cho học viên khi gia sư sửa hình thức học: nói đúng việc đã đổi
     * (chuyển hình thức, hay chỉ đổi link / địa điểm trong cùng hình thức).
     */
    public static String[] deliveryMessage(LearningSpace saved, boolean modeChanged) {
        String cls = "Lớp \"" + saved.getTitle() + "\"";
        if ("OFFLINE".equals(saved.getLearningMode())) {
            return modeChanged
                    ? new String[]{"Lớp học chuyển sang học trực tiếp", cls + " chuyển sang học trực tiếp tại " + saved.getLocationDetails() + "."}
                    : new String[]{"Lớp học đổi địa điểm học", cls + " đổi địa điểm học sang " + saved.getLocationDetails() + "."};
        }
        String link = saved.getMeetingLink();
        if (modeChanged) {
            return new String[]{"Lớp học chuyển sang học online", cls + " chuyển sang học online"
                    + (link == null ? ", gia sư sẽ gửi link phòng học sau." : ", link phòng học: " + link + ".")};
        }
        return link == null
                ? new String[]{"Lớp học gỡ link phòng học", "Gia sư đã gỡ link phòng học của lớp \"" + saved.getTitle() + "\", gia sư sẽ gửi link mới sau."}
                : new String[]{"Lớp học đổi link phòng học", cls + " đổi link phòng học mới: " + link + "."};
    }

    // ------------------------------------------------------------------ đề nghị đổi hình thức học (học viên đồng ý)

    private ClassroomSummaryResponse proposeDelivery(CurrentActor actor, LearningSpace space, LearningSpace draft,
                                                     com.kizuna.features.classroom.entity.ClassDeliveryRequest pending) {
        if (pending != null) {
            throw ClassroomException.conflict("Lớp đang có một đề nghị đổi hình thức học chờ học viên trả lời. "
                    + "Hãy rút đề nghị đó trước khi gửi đề nghị mới.");
        }
        // Đề nghị cũ đã quá hạn nhưng tác vụ nền chưa kịp xử lý: đóng trước (mỗi lớp chỉ 1 đề nghị đang chờ)
        expireStalePending(space);
        OffsetDateTime now = OffsetDateTime.now(clock);
        com.kizuna.features.classroom.entity.ClassDeliveryRequest created = deliveryRequests.save(
                com.kizuna.features.classroom.entity.ClassDeliveryRequest.builder()
                        .space(space)
                        .learningMode(draft.getLearningMode())
                        .meetingLink(draft.getMeetingLink())
                        .locationDetails(draft.getLocationDetails())
                        .expiresAt(now.plusHours(DELIVERY_REPLY_HOURS))
                        .build());
        String tutorName = space.getTutor().getUser() != null ? space.getTutor().getUser().getFullName() : "Gia sư";
        notifyLearner(space, "delivery-request:" + created.getRequestId() + ":sent",
                "Gia sư đề nghị đổi hình thức học",
                tutorName + " đề nghị lớp \"" + space.getTitle() + "\" " + proposalText(space, created) + ". Vui lòng đồng ý hoặc từ chối trước "
                        + vnTime(created.getExpiresAt()) + ". Trong lúc chờ, lớp vẫn học theo hình thức hiện tại.");
        return toSummary(space, actor);
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse acceptDeliveryChange(CurrentActor actor, UUID spaceId) {
        LearningSpace space = loadSpaceForDeliveryReply(actor, spaceId);
        com.kizuna.features.classroom.entity.ClassDeliveryRequest r = requireLivePending(space);
        String change = proposalText(space, r);
        // Áp dụng từ buổi chưa bắt đầu: lớp chỉ lưu MỘT hình thức hiện tại, buổi đã học không bị ảnh hưởng
        applyDelivery(space, r.getLearningMode(), r.getMeetingLink(), r.getLocationDetails());
        LearningSpace saved = spaceRepository.save(space);
        closeRequest(r, com.kizuna.features.classroom.entity.ClassDeliveryRequest.ACCEPTED, null);
        notifyTutor(saved, "delivery-request:" + r.getRequestId() + ":accepted", "Học viên đồng ý đổi hình thức học",
                learnerName(saved) + " đã đồng ý cho lớp \"" + saved.getTitle() + "\" " + change + ". Áp dụng từ buổi học tiếp theo.");
        return toSummary(saved, actor);
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse declineDeliveryChange(CurrentActor actor, UUID spaceId, String rawReason) {
        String reason = rawReason == null ? "" : rawReason.strip();
        if (reason.isEmpty()) {
            throw ClassroomException.field("reason", "Vui lòng nhập lý do từ chối để gia sư biết và điều chỉnh.");
        }
        if (reason.length() > 1000) {
            throw ClassroomException.field("reason", "Lý do tối đa 1000 ký tự.");
        }
        LearningSpace space = loadSpaceForDeliveryReply(actor, spaceId);
        com.kizuna.features.classroom.entity.ClassDeliveryRequest r = requireLivePending(space);
        closeRequest(r, com.kizuna.features.classroom.entity.ClassDeliveryRequest.DECLINED, reason);
        notifyTutor(space, "delivery-request:" + r.getRequestId() + ":declined", "Học viên từ chối đổi hình thức học",
                learnerName(space) + " từ chối đề nghị lớp \"" + space.getTitle() + "\" " + proposalText(space, r) + ". Lý do: " + reason + " Lớp giữ hình thức học hiện tại.");
        return toSummary(space, actor);
    }

    @Override
    @Transactional
    public ClassroomSummaryResponse withdrawDeliveryChange(CurrentActor actor, UUID spaceId) {
        requireDeliveryRequests();
        spaceRepository.lockById(spaceId);
        LearningSpace space = loadManageableSpace(actor, spaceId);
        com.kizuna.features.classroom.entity.ClassDeliveryRequest r = livePendingRequest(space);
        if (r == null) {
            throw ClassroomException.conflict("Lớp không có đề nghị đổi hình thức học nào đang chờ học viên trả lời.");
        }
        closeRequest(r, com.kizuna.features.classroom.entity.ClassDeliveryRequest.WITHDRAWN, null);
        String tutorName = space.getTutor().getUser() != null ? space.getTutor().getUser().getFullName() : "Gia sư";
        notifyLearner(space, "delivery-request:" + r.getRequestId() + ":withdrawn", "Gia sư đã rút đề nghị đổi hình thức học",
                tutorName + " đã rút đề nghị lớp \"" + space.getTitle() + "\" " + proposalText(space, r) + ". "
                        + "Lớp giữ hình thức học hiện tại, bạn không cần làm gì thêm.");
        return toSummary(space, actor);
    }

    @Override
    @Transactional
    public int closeStaleDeliveryRequests() {
        if (deliveryRequests == null) return 0;
        int closed = 0;
        for (com.kizuna.features.classroom.entity.ClassDeliveryRequest r : deliveryRequests.findPendingOfInactiveSpaces(LearningSpaceStatus.ACTIVE)) {
            closeRequest(r, com.kizuna.features.classroom.entity.ClassDeliveryRequest.CANCELLED, null);
            closed++;
        }
        for (com.kizuna.features.classroom.entity.ClassDeliveryRequest r
                : deliveryRequests.findPendingExpiredBefore(OffsetDateTime.now(clock))) {
            if (!com.kizuna.features.classroom.entity.ClassDeliveryRequest.PENDING.equals(r.getStatus())) continue;
            expireRequest(r);
            closed++;
        }
        return closed;
    }

    private LearningSpace loadSpaceForDeliveryReply(CurrentActor actor, UUID spaceId) {
        requireDeliveryRequests();
        // Khóa dòng lớp: đồng ý / từ chối / gia sư rút gửi cùng lúc chạy lần lượt, thao tác sau thấy trạng thái mới nhất
        spaceRepository.lockById(spaceId);
        LearningSpace space = loadAccessibleSpace(actor, spaceId);
        if (!isLearnerOf(actor, space)) {
            throw ClassroomException.forbidden("Chỉ học viên của lớp mới được trả lời đề nghị đổi hình thức học.");
        }
        if (space.getStatus() != LearningSpaceStatus.ACTIVE) {
            throw ClassroomException.conflict("Lớp học không còn hoạt động nên không thể đổi hình thức học.");
        }
        return space;
    }

    private com.kizuna.features.classroom.entity.ClassDeliveryRequest requireLivePending(LearningSpace space) {
        com.kizuna.features.classroom.entity.ClassDeliveryRequest r = livePendingRequest(space);
        if (r != null) return r;
        boolean stale = deliveryRequests.findFirstBySpace_SpaceIdAndStatus(space.getSpaceId(),
                com.kizuna.features.classroom.entity.ClassDeliveryRequest.PENDING).isPresent();
        throw ClassroomException.conflict(stale
                ? "Đề nghị đổi hình thức học đã quá hạn trả lời. Lớp giữ hình thức học hiện tại."
                : "Lớp không có đề nghị đổi hình thức học nào đang chờ bạn trả lời.");
    }

    /** Đề nghị đang chờ và còn hạn trả lời của lớp; null nếu không có. */
    private com.kizuna.features.classroom.entity.ClassDeliveryRequest livePendingRequest(LearningSpace space) {
        if (deliveryRequests == null || space.getSpaceId() == null) return null;
        return deliveryRequests.findFirstBySpace_SpaceIdAndStatus(space.getSpaceId(),
                        com.kizuna.features.classroom.entity.ClassDeliveryRequest.PENDING)
                .filter(r -> r.getExpiresAt().isAfter(OffsetDateTime.now(clock)))
                .orElse(null);
    }

    private void expireStalePending(LearningSpace space) {
        deliveryRequests.findFirstBySpace_SpaceIdAndStatus(space.getSpaceId(),
                        com.kizuna.features.classroom.entity.ClassDeliveryRequest.PENDING)
                .ifPresent(this::expireRequest);
    }

    private void expireRequest(com.kizuna.features.classroom.entity.ClassDeliveryRequest r) {
        closeRequest(r, com.kizuna.features.classroom.entity.ClassDeliveryRequest.EXPIRED, null);
        LearningSpace space = r.getSpace();
        notifyTutor(space, "delivery-request:" + r.getRequestId() + ":expired", "Đề nghị đổi hình thức học đã hết hạn",
                learnerName(space) + " chưa trả lời đề nghị lớp \"" + space.getTitle() + "\" " + proposalText(space, r) + " trong "
                        + DELIVERY_REPLY_HOURS + " giờ nên đề nghị đã tự hủy. Lớp giữ hình thức học hiện tại.");
    }

    private void closeRequest(com.kizuna.features.classroom.entity.ClassDeliveryRequest r, String status, String reason) {
        r.setStatus(status);
        r.setDeclineReason(reason);
        r.setRespondedAt(OffsetDateTime.now(clock));
        deliveryRequests.save(r);
    }

    private void requireDeliveryRequests() {
        if (deliveryRequests == null) {
            throw ClassroomException.conflict("Chức năng đề nghị đổi hình thức học chưa sẵn sàng.");
        }
    }

    private void notifyLearner(LearningSpace space, String key, String title, String content) {
        if (notificationEvents == null || space.getLearner() == null || space.getLearner().getUser() == null) return;
        notificationEvents.publish("classroom:" + space.getSpaceId() + ":" + key, "CONNECTION", title, content,
                LEARNER_CLASSES_PATH, List.of(space.getLearner().getUser().getUserId()));
    }

    private static String vnTime(OffsetDateTime t) {
        return t.atZoneSameInstant(ClassScheduleRules.VN_ZONE).format(HH_MM_DD_MM);
    }

    /** Đề nghị mới nhất của từng lớp (một câu truy vấn). */
    private Map<UUID, com.kizuna.features.classroom.entity.ClassDeliveryRequest> latestDeliveryRequestsOf(List<LearningSpace> spaces) {
        if (deliveryRequests == null || spaces.isEmpty()) return Map.of();
        Map<UUID, com.kizuna.features.classroom.entity.ClassDeliveryRequest> result = new HashMap<>();
        for (com.kizuna.features.classroom.entity.ClassDeliveryRequest r
                : deliveryRequests.findLatestBySpaceIds(spaces.stream().map(LearningSpace::getSpaceId).toList())) {
            result.put(r.getSpace().getSpaceId(), r);
        }
        return result;
    }

    /**
     * Đề nghị hiển thị kèm lớp: đang chờ (còn hạn) cho cả hai bên; đã bị từ chối / hết hạn trong 7 ngày gần đây chỉ cho gia sư.
     * Lớp không còn hoạt động thì không hiện.
     */
    private com.kizuna.features.classroom.dto.ClassDeliveryChangeResponse deliveryChangeView(
            LearningSpace space, CurrentActor actor, com.kizuna.features.classroom.entity.ClassDeliveryRequest r) {
        if (r == null || space.getStatus() != LearningSpaceStatus.ACTIVE) return null;
        OffsetDateTime now = OffsetDateTime.now(clock);
        boolean visible = switch (r.getStatus()) {
            case com.kizuna.features.classroom.entity.ClassDeliveryRequest.PENDING -> r.getExpiresAt().isAfter(now)
                    || isTutorOf(actor, space);
            case com.kizuna.features.classroom.entity.ClassDeliveryRequest.DECLINED,
                 com.kizuna.features.classroom.entity.ClassDeliveryRequest.EXPIRED -> isTutorOf(actor, space)
                    && r.getRespondedAt() != null && r.getRespondedAt().isAfter(now.minusDays(DELIVERY_RESULT_DAYS));
            default -> false;
        };
        if (!visible) return null;
        // Đang chờ nhưng đã quá hạn (tác vụ nền chưa kịp xử lý): gia sư thấy như đã hết hạn
        String status = com.kizuna.features.classroom.entity.ClassDeliveryRequest.PENDING.equals(r.getStatus())
                && !r.getExpiresAt().isAfter(now) ? com.kizuna.features.classroom.entity.ClassDeliveryRequest.EXPIRED : r.getStatus();
        return new com.kizuna.features.classroom.dto.ClassDeliveryChangeResponse(r.getRequestId(), r.getLearningMode(),
                r.getLocationDetails(), status, r.getDeclineReason(), r.getExpiresAt(), r.getRespondedAt(), r.getCreatedAt(),
                r.getMeetingLink());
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
                        .stream().map(ClassScheduleResponse::of).toList() : List.of(),
                saved && deliveryRequests != null
                        ? deliveryRequests.findFirstBySpace_SpaceIdOrderByCreatedAtDesc(space.getSpaceId()).orElse(null) : null);
    }

    private ClassroomSummaryResponse toSummary(LearningSpace space, CurrentActor actor, ClassSessionCalendar.Progress progress,
                                               long materialCount, List<ClassScheduleResponse> schedules,
                                               com.kizuna.features.classroom.entity.ClassDeliveryRequest latestDeliveryRequest) {
        return toSummary(space, actor, progress, materialCount, schedules, latestDeliveryRequest, tutorHasMembership(space));
    }

    /** @param tutorActive gia sư của lớp còn gói hội viên (listMine tính sẵn một lần cho cả danh sách). */
    private ClassroomSummaryResponse toSummary(LearningSpace space, CurrentActor actor, ClassSessionCalendar.Progress progress,
                                               long materialCount, List<ClassScheduleResponse> schedules,
                                               com.kizuna.features.classroom.entity.ClassDeliveryRequest latestDeliveryRequest,
                                               boolean tutorActive) {
        boolean tutorInactive = !tutorActive;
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
                .deliveryChange(deliveryChangeView(space, actor, latestDeliveryRequest))
                .connectionChanges(space.getStatus() == LearningSpaceStatus.PENDING_CONFIRM && space.getSpaceId() != null
                        ? connectionChanges(space, schedules.stream()
                                .map(sl -> new int[]{sl.dayOfWeek(), sl.startTime().toSecondOfDay(), sl.endTime().toSecondOfDay()}).toList())
                        : List.of())
                .reviewed(space.getReviewRating() != null)
                .reviewRating(space.getReviewRating() == null ? null : space.getReviewRating().intValue())
                .reviewComment(space.getReviewComment())
                .tutorLocked(isLockedAccount(tutorUser) && space.getStatus() == LearningSpaceStatus.ACTIVE)
                .learnerLocked(isLockedAccount(learnerUser) && space.getStatus() == LearningSpaceStatus.ACTIVE)
                .build();
    }

    /** Tài khoản bị Quản lý khóa (Tạm khóa / Cấm / khóa): lớp vẫn hoạt động, trang lớp chỉ hiện dòng nhắc. */
    static boolean isLockedAccount(User user) {
        if (user == null || user.getAccountStatus() == null) return false;
        return switch (user.getAccountStatus()) {
            case SUSPENDED, BANNED, LOCKED -> true;
            default -> false;
        };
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
