package com.kizuna.features.booking.service.impl;

import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.exception.ResourceNotFoundException;
import com.kizuna.core.repository.LearnerRepository;
import com.kizuna.core.repository.TutorRepository;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.features.booking.dto.request.ConnectionSlotRequestDTO;
import com.kizuna.features.booking.dto.request.CreateConnectionRequestDTO;
import com.kizuna.features.booking.dto.request.RespondConnectionRequestDTO;
import com.kizuna.features.booking.dto.response.ConnectionRequestResponseDTO;
import com.kizuna.features.booking.entity.*;
import com.kizuna.features.booking.repository.ConnectionRequestRepository;
import com.kizuna.features.booking.repository.ConnectionRequestSlotRepository;
import com.kizuna.features.booking.repository.TrialBookingHistoryRepository;
import com.kizuna.features.booking.repository.TrialBookingRepository;
import com.kizuna.features.booking.service.BookingLimits;
import com.kizuna.features.booking.service.ConnectionBusyLoader;
import com.kizuna.features.booking.service.ConnectionRequestService;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.BusyIndex;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.BusyKind;
import com.kizuna.features.booking.service.ConnectionSchedulePlanner.PlannedSession;
import com.kizuna.features.tutor_search.service.TutorScheduleService;
import com.kizuna.features.verification.entity.TutorVerificationStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class ConnectionRequestServiceImpl implements ConnectionRequestService {

    /** Thời lượng một ca học chính thức được phép chọn (phút). */
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final UUID NO_REQUEST = new UUID(0L, 0L);
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final UserRepository userRepository;
    private final LearnerRepository learnerRepository;
    private final TutorRepository tutorRepository;
    private final ConnectionRequestRepository connectionRequestRepository;
    private final ConnectionRequestSlotRepository slotRepository;
    private final TrialBookingRepository trialBookingRepository;
    private final TrialBookingHistoryRepository trialBookingHistoryRepository;
    private final TutorScheduleService tutorScheduleService;
    private final JdbcTemplate jdbcTemplate;
    private final ConnectionBusyLoader busyLoader;

    /** Thông báo tự động (FE-12). Không bắt buộc, nên test dựng service bằng tay vẫn chạy. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.notification.service.NotificationEvents notificationEvents;

    /** Bài đăng của gia sư quyết định hình thức được nhận. Không bắt buộc (test dựng tay) → chỉ cho ONLINE. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.tutor_post.repository.TutorPostRepository tutorPostRepository;

    /** Gói hội viên (FE-09): gia sư hết gói không nhận học viên mới. Không bắt buộc (test dựng tay) → bỏ qua kiểm tra. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.payment.service.TutorMembershipService membershipService;

    static final String TUTOR_NO_MEMBERSHIP_FOR_LEARNER =
            "Gia sư hiện chưa sẵn sàng nhận học viên mới. Vui lòng chọn gia sư khác.";
    static final String TUTOR_NO_MEMBERSHIP_FOR_TUTOR =
            "Bạn chưa có gói hội viên còn hạn nên chưa thể nhận học viên mới. Vui lòng đăng ký hoặc gia hạn gói.";

    /** Cùng điều kiện với trang tìm kiếm (TutorSearchSpecification) để gia sư bị ẩn thì cũng không đặt được. */
    private void requireActiveMembership(Tutor tutor, String message) {
        if (membershipService != null && !membershipService.hasActiveMembership(tutor.getTutorId(), LocalDate.now(VN_ZONE))) {
            throw new BadRequestException(message);
        }
    }

    /**
     * Hình thức học của yêu cầu: trống = ONLINE; phải nằm trong hình thức dạy của bài đăng đang hiển thị
     * (ONLINE | OFFLINE | BOTH). Gia sư chưa khai báo hình thức dạy chỉ nhận học online.
     */
    String resolveLearningMode(UUID tutorId, String requested) {
        String mode = requested == null || requested.isBlank() ? "ONLINE" : requested.trim().toUpperCase(java.util.Locale.ROOT);
        if (!mode.equals("ONLINE") && !mode.equals("OFFLINE")) {
            throw new BadRequestException("Hình thức học không hợp lệ.");
        }
        String format = tutorPostRepository == null ? null
                : tutorPostRepository.findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(
                        tutorId, com.kizuna.features.tutor_post.entity.TutorPostStatus.PUBLISHED)
                .map(com.kizuna.features.tutor_post.entity.TutorPost::getTeachingFormat)
                .map(f -> f.trim().toUpperCase(java.util.Locale.ROOT))
                .orElse(null);
        boolean allowed = "BOTH".equals(format) || mode.equals(format == null ? "ONLINE" : format);
        if (!allowed) {
            throw new BadRequestException(mode.equals("OFFLINE")
                    ? "Gia sư này chỉ dạy online. Vui lòng chọn học online."
                    : "Gia sư này chỉ dạy trực tiếp. Vui lòng chọn học trực tiếp.");
        }
        return mode;
    }

    /** Môn học viên chọn và độ dài một buổi gia sư đã đăng cho môn đó. */
    record Subject(String label, int sessionMinutes) {
    }

    /**
     * Môn phải có trong bảng học phí của bài đăng đang hiển thị, kèm thời lượng buổi gia sư đã đăng:
     * độ dài ca kết nối luôn theo đúng bài đăng, không có giá trị mặc định.
     */
    Subject resolveSubject(UUID tutorId, String subjectLevel) {
        String code = trimToNull(subjectLevel);
        if (code == null) {
            throw new BadRequestException("Vui lòng chọn môn học.");
        }
        var item = tutorPostRepository == null ? null
                : tutorPostRepository.findFirstByTutorTutorIdAndStatusOrderByReviewedAtDesc(
                        tutorId, com.kizuna.features.tutor_post.entity.TutorPostStatus.PUBLISHED)
                .map(com.kizuna.features.tutor_post.entity.TutorPost::getPriceItems)
                .orElse(List.of()).stream()
                .filter(i -> i != null && code.equalsIgnoreCase(i.level()) && i.sessionMinutes() != null && i.sessionMinutes() > 0)
                .findFirst().orElse(null);
        if (item == null) {
            throw new BadRequestException("Gia sư không dạy môn này hoặc chưa đăng thời lượng buổi học cho môn này. Vui lòng chọn môn khác.");
        }
        var level = com.kizuna.features.tutor_post.entity.PriceLevel.fromCode(item.level());
        return new Subject(level != null ? level.label() : item.level(), item.sessionMinutes());
    }


    public ConnectionRequestServiceImpl(UserRepository userRepository,
                                        LearnerRepository learnerRepository,
                                        TutorRepository tutorRepository,
                                        ConnectionRequestRepository connectionRequestRepository,
                                        ConnectionRequestSlotRepository slotRepository,
                                        TrialBookingRepository trialBookingRepository,
                                        TrialBookingHistoryRepository trialBookingHistoryRepository,
                                        @Lazy TutorScheduleService tutorScheduleService,
                                        JdbcTemplate jdbcTemplate,
                                        ConnectionBusyLoader busyLoader) {
        this.userRepository = userRepository;
        this.learnerRepository = learnerRepository;
        this.tutorRepository = tutorRepository;
        this.connectionRequestRepository = connectionRequestRepository;
        this.slotRepository = slotRepository;
        this.trialBookingRepository = trialBookingRepository;
        this.trialBookingHistoryRepository = trialBookingHistoryRepository;
        this.tutorScheduleService = tutorScheduleService;
        this.jdbcTemplate = jdbcTemplate;
        this.busyLoader = busyLoader;
    }

    // ------------------------------------------------------------------ tạo yêu cầu

    @Override
    @Transactional(readOnly = true)
    public String directBlockReason(String learnerEmail, UUID tutorId) {
        return userRepository.findByEmail(learnerEmail)
                .flatMap(learnerRepository::findByUser)
                .map(learner -> directBlockReason(learner.getLearnerId(), tutorId))
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public String relationStatus(String learnerEmail, UUID tutorId) {
        return userRepository.findByEmail(learnerEmail)
                .flatMap(learnerRepository::findByUser)
                .map(learner -> {
                    UUID learnerId = learner.getLearnerId();
                    // Cùng truy vấn với luật chặn (directBlockReason / trialBlockReason) để trang gia sư không lệch backend
                    if (connectionRequestRepository.existsActiveDirectConnection(learnerId, tutorId)) return "STUDYING";
                    if (connectionRequestRepository.existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(
                            learnerId, tutorId, ConnectionRequestType.DIRECT, ConnectionRequestStatus.PENDING)) return "PENDING_DIRECT";
                    if (trialBookingRepository.existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusIn(
                            learnerId, tutorId, BookingLimits.OPEN_TRIAL_STATUSES)) return "TRIAL_OPEN";
                    return "NONE";
                })
                .orElse("NONE");
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, String> relationsOfLearner(String learnerEmail) {
        Map<String, String> result = new LinkedHashMap<>();
        userRepository.findByEmail(learnerEmail).flatMap(learnerRepository::findByUser).ifPresent(learner -> {
            for (Object[] row : connectionRequestRepository.findRelationsOfLearner(learner.getLearnerId())) {
                int level = ((Number) row[1]).intValue();
                result.put(String.valueOf(row[0]), level == 1 ? "STUDYING" : level == 2 ? "PENDING_DIRECT"
                        : level == 3 ? "TRIAL_OPEN" : "TRIAL_DONE");
            }
        });
        return result;
    }

    /**
     * Lịch bận của học viên đang đăng nhập để lịch chọn giờ tô xám (backend vẫn kiểm tra lại lúc gửi / đồng ý):
     * weekly = lớp đang mở + ca đã được gia sư đồng ý mà chưa mở lớp (dayOfWeek 1 = Chủ nhật ... 7 = Thứ Bảy);
     * trials = học thử đang chờ duyệt hoặc đã chốt, chưa kết thúc (date "yyyy-MM-dd", giờ Việt Nam).
     * shortcut: lịch lớp tính theo lịch hằng tuần (không xét buổi dời / hủy lẻ); backend vẫn chặn chính xác theo ngày.
     */
    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> learnerSchedule(String learnerEmail) {
        UUID learnerId = userRepository.findByEmail(learnerEmail).flatMap(learnerRepository::findByUser)
                .map(Learner::getLearnerId).orElse(null);
        List<Map<String, Object>> weekly = new ArrayList<>();
        List<Map<String, Object>> trials = new ArrayList<>();
        if (learnerId != null) {
            jdbcTemplate.query("""
                    SELECT (c.day_of_week % 7) + 1 AS dow, to_char(c.start_time, 'HH24:MI') AS s, to_char(c.end_time, 'HH24:MI') AS e,
                           ls.title AS title, tu.full_name AS tutor_name
                    FROM class_schedules c
                    JOIN learning_spaces ls ON ls.space_id = c.space_id
                    JOIN tutors t ON t.tutor_id = ls.tutor_id JOIN users tu ON tu.user_id = t.user_id
                    WHERE ls.learner_id = ? AND ls.status IN ('ACTIVE', 'PAUSED', 'PENDING_CONFIRM')
                      AND (c.active_until IS NULL OR c.active_until > CURRENT_TIMESTAMP)
                    """, rs -> {
                weekly.add(busyItem(rs.getInt("dow"), rs.getString("s"), rs.getString("e"), "CLASS",
                        "lớp " + rs.getString("title") + " với " + rs.getString("tutor_name")));
            }, learnerId);
            jdbcTemplate.query("""
                    SELECT sl.day_of_week AS dow, to_char(sl.start_time, 'HH24:MI') AS s,
                           to_char(COALESCE(sl.end_time, sl.start_time + INTERVAL '30 minutes'), 'HH24:MI') AS e,
                           tu.full_name AS tutor_name
                    FROM connection_request_slots sl
                    JOIN connection_requests cr ON cr.request_id = sl.request_id
                    JOIN tutors t ON t.tutor_id = cr.tutor_id JOIN users tu ON tu.user_id = t.user_id
                    WHERE cr.learner_id = ? AND cr.request_type = 'DIRECT' AND cr.status = 'ACCEPTED'
                      AND NOT EXISTS (SELECT 1 FROM connection_request_sessions x WHERE x.request_id = cr.request_id)
                      AND NOT EXISTS (SELECT 1 FROM learning_spaces ls WHERE ls.tutor_id = cr.tutor_id AND ls.learner_id = cr.learner_id
                                        AND ls.created_at >= COALESCE(cr.responded_at, cr.created_at))
                    """, rs -> {
                weekly.add(busyItem(rs.getInt("dow"), rs.getString("s"), rs.getString("e"), "CONNECTION",
                        "ca đã kết nối với " + rs.getString("tutor_name")));
            }, learnerId);
            jdbcTemplate.query("""
                    SELECT to_char(tb.scheduled_start_time AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD') AS d,
                           to_char(tb.scheduled_start_time AT TIME ZONE 'Asia/Ho_Chi_Minh', 'HH24:MI') AS s,
                           to_char(tb.scheduled_end_time AT TIME ZONE 'Asia/Ho_Chi_Minh', 'HH24:MI') AS e,
                           tb.booking_status AS status, CAST(tb.tutor_id AS VARCHAR) AS tutor_id, tu.full_name AS tutor_name
                    FROM trial_bookings tb
                    JOIN tutors t ON t.tutor_id = tb.tutor_id JOIN users tu ON tu.user_id = t.user_id
                    WHERE tb.learner_id = ? AND tb.booking_status IN ('PENDING', 'CONFIRMED', 'RESCHEDULED')
                      AND tb.scheduled_end_time > CURRENT_TIMESTAMP
                    ORDER BY tb.scheduled_start_time
                    """, rs -> {
                Map<String, Object> t = new java.util.LinkedHashMap<>();
                t.put("date", rs.getString("d"));
                t.put("startTime", rs.getString("s"));
                t.put("endTime", rs.getString("e"));
                t.put("status", rs.getString("status"));
                t.put("tutorId", rs.getString("tutor_id"));
                t.put("tutorName", rs.getString("tutor_name"));
                trials.add(t);
            }, learnerId);
        }
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("weekly", weekly);
        data.put("trials", trials);
        return data;
    }

    private static Map<String, Object> busyItem(int dow, String start, String end, String kind, String label) {
        Map<String, Object> item = new java.util.LinkedHashMap<>();
        item.put("dayOfWeek", dow);
        item.put("startTime", start);
        item.put("endTime", end);
        item.put("kind", kind);
        item.put("label", label);
        return item;
    }

    /**
     * Lý do học viên chưa gửi được yêu cầu kết nối tới gia sư này; null nếu gửi được.
     * Dùng chung cho lúc tạo yêu cầu và nút "Kết nối" trên trang gia sư để hai nơi không lệch nhau.
     */
    private String directBlockReason(UUID learnerId, UUID tutorId) {
        if (connectionRequestRepository.existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatusAndRespondedAtAfter(
                learnerId, tutorId, ConnectionRequestType.DIRECT, ConnectionRequestStatus.DECLINED,
                OffsetDateTime.now().minusHours(BookingLimits.DECLINE_COOLDOWN_HOURS))) {
            return "Gia sư vừa từ chối yêu cầu kết nối của bạn. Bạn có thể gửi lại sau "
                    + BookingLimits.DECLINE_COOLDOWN_HOURS + " giờ, hoặc chọn gia sư khác.";
        }
        // Chỉ khóa kết nối (DIRECT) đã được nhận và còn buổi mới tính là "đã kết nối"
        if (connectionRequestRepository.existsActiveDirectConnection(learnerId, tutorId)) {
            return "Bạn đang có khóa học kết nối với gia sư này. Hãy vào lớp học để trao đổi lịch học.";
        }
        if (connectionRequestRepository.existsByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(
                learnerId, tutorId, ConnectionRequestType.DIRECT, ConnectionRequestStatus.PENDING)) {
            return "Bạn đã gửi yêu cầu kết nối tới gia sư này và đang chờ gia sư phản hồi.";
        }
        // Học thử trước rồi mới kết nối: còn buổi học thử chưa kết thúc với gia sư này thì chờ học xong (hoặc hủy buổi đó)
        if (trialBookingRepository.existsByLearnerLearnerIdAndTutorTutorIdAndBookingStatusInAndScheduledEndTimeAfter(
                learnerId, tutorId, BookingLimits.OPEN_TRIAL_STATUSES, OffsetDateTime.now())) {
            return "Bạn đang có buổi học thử với gia sư này. Hãy học thử xong hoặc hủy buổi học thử rồi gửi yêu cầu kết nối.";
        }
        return null;
    }

    @Override
    @Transactional
    public ConnectionRequestResponseDTO createDirectRequest(String learnerEmail, CreateConnectionRequestDTO request) {
        User learnerUser = userRepository.findByEmail(learnerEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin tài khoản người dùng"));
        if (!hasRole(learnerUser, "ROLE_LEARNER")) {
            throw new AccessDeniedException("Chỉ tài khoản học viên mới có thể gửi yêu cầu kết nối gia sư");
        }

        Tutor tutor = tutorRepository.findById(request.getTutorId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gia sư với mã yêu cầu"));
        if (tutor.getVerificationStatus() != TutorVerificationStatus.APPROVED) {
            throw new BadRequestException("Gia sư hiện chưa sẵn sàng nhận học viên mới. Vui lòng chọn gia sư đã được phê duyệt.");
        }
        requireActiveMembership(tutor, TUTOR_NO_MEMBERSHIP_FOR_LEARNER);

        String learningMode = resolveLearningMode(tutor.getTutorId(), request.getLearningMode());
        String location = trimToNull(request.getLocationDetails());
        if ("OFFLINE".equals(learningMode) && location == null) {
            throw new BadRequestException("Vui lòng nhập khu vực / địa điểm học khi chọn học trực tiếp.");
        }
        Subject subject = resolveSubject(tutor.getTutorId(), request.getSubjectLevel());

        Learner learner = learnerRepository.findByUser(learnerUser)
                .orElseGet(() -> learnerRepository.save(Learner.builder().user(learnerUser).build()));
        String level = trimToNull(request.getCurrentLevel());
        // Mục tiêu của yêu cầu kết nối là đúng môn đã chọn (thẻ của gia sư hiện "Mục tiêu: JLPT N3")
        String goals = subject.label();
        if (level != null) learner.setCurrentLevel(level);
        if (goals != null) learner.setLearningGoals(goals);
        learner = learnerRepository.save(learner);

        lockTutor(tutor.getTutorId());

        UUID learnerId = learner.getLearnerId();
        UUID tutorId = tutor.getTutorId();
        // Yêu cầu cũ đã quá hạn với gia sư này không còn tính là "đang chờ". Chỉ xử lý cặp này;
        // phần còn lại do BookingExpiryScheduler quét định kỳ.
        OffsetDateTime checkedAt = OffsetDateTime.now();
        for (ConnectionRequest stale : connectionRequestRepository.findStaleDirectOfPairLocked(
                learnerId, tutorId, ConnectionRequestStatus.PENDING, checkedAt.minusHours(BookingLimits.DIRECT_RESPONSE_HOURS))) {
            expireDirect(stale, NO_RESPONSE_REASON, checkedAt);
        }
        // Học viên đổi giờ: đóng yêu cầu đang chờ trước khi kiểm tra. Giờ mới không hợp lệ thì cả giao dịch hoàn tác, yêu cầu cũ giữ nguyên.
        boolean replaced = false;
        if (request.isReplacePending()) {
            for (ConnectionRequest old : connectionRequestRepository.findByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(
                    learnerId, tutorId, ConnectionRequestType.DIRECT, ConnectionRequestStatus.PENDING)) {
                old.setStatus(ConnectionRequestStatus.CANCELLED);
                old.setRespondedAt(checkedAt);
                old.setResponseMessage("Học viên đã đổi sang giờ khác");
                connectionRequestRepository.save(old);
                replaced = true;
            }
        }
        String blocked = directBlockReason(learnerId, tutorId);
        if (blocked != null) throw new ConflictException(blocked);

        // Yêu cầu kết nối chỉ là ĐỀ NGHỊ: học viên gửi thứ + giờ bắt đầu mong muốn. KHÔNG tạo buổi học, KHÔNG giữ chỗ;
        // gia sư trao đổi với học viên rồi đồng ý (lúc đó cả ca bị khóa) và tạo lớp học.
        // Độ dài mỗi ca = thời lượng buổi của môn trong bài đăng của gia sư → lưu luôn end_time.
        List<SlotRange> ranges = normalizeSlots(request.getSlots(), subject.sessionMinutes());
        for (SlotRange r : ranges) {
            // Chỉ cần GIỜ BẮT ĐẦU nằm trong lịch rảnh
            SlotRange startOnly = new SlotRange(r.dayOfWeek(), r.start(), r.start().plusMinutes(30));
            if (!tutorScheduleService.isSlotAvailable(tutorId, r.dayOfWeek(), startOnly.start(), startOnly.end())) {
                throw new BadRequestException("Giờ " + dayName(r.dayOfWeek()) + " " + r.start().format(HH_MM)
                        + " nằm ngoài lịch rảnh của gia sư. Vui lòng chọn giờ khác.");
            }
            // Cả ca không được đè lên lịch đã chấp nhận: của gia sư (ca đã nhận, lịch lớp) hoặc của học viên
            // (lớp đang mở, ca đã được gia sư khác đồng ý). Buổi học thử lẻ không chặn (báo gia sư ở thông báo bên dưới).
            SlotConflict taken = slotConflict(tutorId, learnerId, NO_REQUEST, r, today());
            if (taken != null) {
                throw new ConflictException(taken.learnerText(r));
            }
        }

        // Học thử xong, học viên chọn "Học tiếp": yêu cầu của buổi học thử đã xong được thay bằng yêu cầu kết nối này.
        // Buổi đã qua giờ kết thúc mà tác vụ nền chưa kịp chuyển "Đã hoàn thành" cũng tính là đã xong.
        for (TrialBooking done : trialBookingRepository.findByTutorTutorIdAndLearnerLearnerIdAndBookingStatusIn(
                tutorId, learnerId, List.of(TrialBookingStatus.COMPLETED, TrialBookingStatus.CONFIRMED, TrialBookingStatus.RESCHEDULED))) {
            boolean finished = done.getBookingStatus() == TrialBookingStatus.COMPLETED
                    || (done.getScheduledEndTime() != null && !done.getScheduledEndTime().isAfter(checkedAt));
            if (!finished) continue;
            ConnectionRequest trialRequest = done.getConnectionRequest();
            if (trialRequest != null && trialRequest.getStatus() == ConnectionRequestStatus.PENDING) {
                trialRequest.setStatus(ConnectionRequestStatus.CANCELLED);
                trialRequest.setRespondedAt(checkedAt);
                trialRequest.setResponseMessage("Học viên đã gửi yêu cầu kết nối sau buổi học thử");
                connectionRequestRepository.save(trialRequest);
            }
        }

        // Gia sư đề nghị đổi giờ và học viên đã chọn giờ khác: yêu cầu cũ được thay bằng yêu cầu này (giữ lý do của gia sư)
        for (ConnectionRequest old : connectionRequestRepository.findByLearnerLearnerIdAndTutorTutorIdAndRequestTypeAndStatus(
                learnerId, tutorId, ConnectionRequestType.DIRECT, ConnectionRequestStatus.RESCHEDULE_REQUESTED)) {
            old.setStatus(ConnectionRequestStatus.CANCELLED);
            old.setRespondedAt(checkedAt);
            connectionRequestRepository.save(old);
        }

        ConnectionRequest connection = ConnectionRequest.builder()
                .learner(learner)
                .tutor(tutor)
                .requestType(ConnectionRequestType.DIRECT)
                .status(ConnectionRequestStatus.PENDING)
                .learningMode(learningMode)
                .locationDetails("OFFLINE".equals(learningMode) ? location : null)
                .initialMessage(composeInitialMessage(BookingLimits.levelLabel(learner.getCurrentLevel()), goals, trimToNull(request.getInitialMessage())))
                .build();
        // Học viên đồng ý gửi hồ sơ + email + số điện thoại cho gia sư
        com.kizuna.features.booking.service.ContactShare.attachLearnerContact(userRepository, connection, learnerUser,
                request.getContactEmail(), request.getContactPhone(), request.getShareContact());
        for (SlotRange r : ranges) {
            connection.getSlots().add(ConnectionRequestSlot.builder()
                    .connectionRequest(connection)
                    .dayOfWeek(r.dayOfWeek())
                    .startTime(r.start())
                    .endTime(r.end())
                    .build());
        }
        connection = connectionRequestRepository.save(connection);
        // Gửi được yêu cầu mới nghĩa là kết nối cũ (nếu còn "Đã kết nối") không còn lớp nào đang mở: học viên bỏ cách
        // sắp xếp cũ → kết nối cũ "Đã kết thúc", để gia sư từ chối yêu cầu mới là hết hẳn (không tạo lớp từ kết nối cũ)
        connectionRequestRepository.completeOtherAcceptedOfPair(learnerId, tutorId, connection.getRequestId());

        // Ca trùng buổi học thử ĐÃ CHỐT của học viên với gia sư khác: báo luôn ngày lớp bắt đầu được
        StringBuilder trialNotes = new StringBuilder();
        for (SlotRange r : ranges) {
            String note = learnerTrialNote(learnerId, learnerUser.getFullName(), tutorId, r);
            if (note != null) trialNotes.append(' ').append(note);
        }
        notify("connection:" + connection.getRequestId() + ":created",
                replaced ? "Học viên đổi giờ yêu cầu kết nối" : "Có yêu cầu kết nối mới",
                learnerUser.getFullName() + (replaced ? " đã đổi giờ, muốn kết nối học " : " muốn kết nối học ") + subject.label() + " với bạn vào " + slotSummary(connection) + " hằng tuần. "
                        + "Hãy liên hệ học viên để trao đổi, rồi đồng ý hoặc từ chối trong " + BookingLimits.DIRECT_RESPONSE_HOURS + " giờ."
                        + trialNotes,
                TUTOR_DIRECT_PATH, tutor.getUser());
        log.info("Learner {} sent direct connection request {} to tutor {} ({} slot(s))",
                learnerUser.getEmail(), connection.getRequestId(), tutorId, ranges.size());
        return toDTO(connection, learnerUser);
    }

    // ------------------------------------------------------------------ danh sách

    @Override
    @Transactional
    public Page<ConnectionRequestResponseDTO> getMyDirectRequests(String userEmail, String status, int page, int size) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin tài khoản"));
        // Tự hết hạn yêu cầu quá hạn do tác vụ nền BookingExpiryScheduler đảm nhiệm (không chạy ở đây để mở nhanh hơn)
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt"));

        ConnectionRequestStatus statusFilter = null;
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            try {
                statusFilter = ConnectionRequestStatus.valueOf(status.trim().toUpperCase());
            } catch (IllegalArgumentException ignored) {
                // bộ lọc không hợp lệ: trả toàn bộ
            }
        }

        Page<ConnectionRequest> result;
        if (hasRole(user, "ROLE_TUTOR")) {
            Tutor tutor = tutorRepository.findByUser(user).orElse(null);
            if (tutor == null) return Page.empty(pageable);
            result = statusFilter == null
                    ? connectionRequestRepository.findByTutorTutorIdAndRequestType(tutor.getTutorId(), ConnectionRequestType.DIRECT, pageable)
                    : connectionRequestRepository.findByTutorTutorIdAndRequestTypeAndStatus(tutor.getTutorId(), ConnectionRequestType.DIRECT, statusFilter, pageable);
        } else {
            Learner learner = learnerRepository.findByUser(user).orElse(null);
            if (learner == null) return Page.empty(pageable);
            result = statusFilter == null
                    ? connectionRequestRepository.findByLearnerLearnerIdAndRequestType(learner.getLearnerId(), ConnectionRequestType.DIRECT, pageable)
                    : connectionRequestRepository.findByLearnerLearnerIdAndRequestTypeAndStatus(learner.getLearnerId(), ConnectionRequestType.DIRECT, statusFilter, pageable);
        }
        return result.map(cr -> toDTO(cr, user));
    }

    // ------------------------------------------------------------------ gia sư phản hồi

    @Override
    @Transactional
    public ConnectionRequestResponseDTO respond(String tutorEmail, UUID requestId, RespondConnectionRequestDTO request) {
        User tutorUser = userRepository.findByEmail(tutorEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin tài khoản"));
        Tutor tutor = tutorRepository.findByUser(tutorUser)
                .orElseThrow(() -> new AccessDeniedException("Tài khoản của bạn chưa được liên kết với hồ sơ gia sư"));

        // Khóa theo gia sư TRƯỚC khi khóa dòng yêu cầu: mọi thao tác của gia sư khóa cùng một thứ tự, tránh deadlock
        lockTutor(tutor.getTutorId());
        ConnectionRequest connection = findDirectRequest(requestId);
        if (!connection.getTutor().getTutorId().equals(tutor.getTutorId())) {
            throw new AccessDeniedException("Bạn không có quyền thao tác trên yêu cầu kết nối này");
        }
        if (connection.getStatus() != ConnectionRequestStatus.PENDING) {
            throw new BadRequestException("Yêu cầu kết nối này đã được xử lý trước đó");
        }
        if (isStaleDirect(connection, OffsetDateTime.now())) {
            // Tác vụ nền sẽ chuyển yêu cầu này sang "Đã hết hạn"
            throw new BadRequestException("Yêu cầu kết nối này đã hết hạn phản hồi. Học viên có thể gửi lại yêu cầu mới.");
        }

        String action = request.getAction() == null ? "" : request.getAction().trim().toUpperCase();
        String message = trimToNull(request.getMessage());
        OffsetDateTime now = OffsetDateTime.now();

        if ("ACCEPT".equals(action)) {
            requireActiveMembership(tutor, TUTOR_NO_MEMBERSHIP_FOR_TUTOR);
            UUID learnerId = connection.getLearner().getLearnerId();
            // Đang học với nhau (lớp đang mở hoặc đã kết nối chờ tạo lớp): không nhận thêm kết nối thứ hai
            if (connectionRequestRepository.existsActiveDirectConnection(learnerId, tutor.getTutorId())) {
                throw new ConflictException("Bạn đang kết nối với học viên này. Hãy từ chối yêu cầu này và trao đổi lịch học trong lớp hiện tại.");
            }
            if (!connection.getSessions().isEmpty()) {
                ensureSessionsFreeForAccept(connection, learnerId);
            } else {
                // Ca hằng tuần dài theo thời lượng môn (end_time lưu lúc học viên gửi): cả ca không được đè lên
                // ca đã nhận cho học viên khác hay lớp chính thức. Buổi học thử lẻ không chặn (lớp bắt đầu sau buổi đó).
                // Kiểm tra lại lúc đồng ý vì lịch có thể đã đổi kể từ lúc học viên gửi
                for (ConnectionRequestSlot slot : connection.getSlots()) {
                    ensureSlotFreeForAccept(tutor.getTutorId(), learnerId, connection.getRequestId(), rangeOf(slot));
                }
            }
            connection.setStatus(ConnectionRequestStatus.ACCEPTED);
            connection.setRespondedAt(now);
            connection.setResponseMessage(message);
            connection = connectionRequestRepository.save(connection);
            // Mỗi cặp chỉ một kết nối đang hiệu lực (dữ liệu cũ có thể còn kết nối "Đã kết nối" treo)
            connectionRequestRepository.completeOtherAcceptedOfPair(learnerId, tutor.getTutorId(), connection.getRequestId());
            cancelOpenTrials(connection, tutorUser, now);
            cancelLearnerConflictingPending(connection, tutorUser, now);
        } else if ("DECLINE".equals(action) || "RESCHEDULE".equals(action)) {
            // Từ chối kết nối hoặc đề nghị đổi giờ: bắt buộc lý do để học viên đọc
            if (message == null) {
                throw new BadRequestException("DECLINE".equals(action)
                        ? "Vui lòng nhập lý do từ chối để học viên được biết."
                        : "Vui lòng nhập lý do đề nghị đổi giờ để học viên chọn giờ phù hợp hơn.");
            }
            connection.setStatus("DECLINE".equals(action)
                    ? ConnectionRequestStatus.DECLINED : ConnectionRequestStatus.RESCHEDULE_REQUESTED);
            connection.setRespondedAt(now);
            connection.setResponseMessage(message);
            connection = connectionRequestRepository.save(connection);
        } else {
            throw new BadRequestException("Hành động không hợp lệ. Vui lòng chọn đồng ý, đề nghị đổi giờ hoặc từ chối.");
        }

        String tutorName = tutorUser.getFullName();
        if ("ACCEPT".equals(action)) {
            notify("connection:" + connection.getRequestId() + ":accepted", "Gia sư đã đồng ý kết nối",
                    tutorName + " đã đồng ý dạy bạn" + courseSummary(connection) + "."
                            + (message != null ? " Lời nhắn: " + message : ""),
                    LEARNER_DIRECT_PATH, connection.getLearner().getUser());
        } else if ("RESCHEDULE".equals(action)) {
            notify("connection:" + connection.getRequestId() + ":reschedule", "Gia sư đề nghị đổi giờ học",
                    tutorName + " muốn bạn chọn giờ học khác. Lý do: " + message
                            + " Bạn có thể gửi lại yêu cầu với giờ khác.",
                    LEARNER_DIRECT_PATH, connection.getLearner().getUser());
        } else {
            notify("connection:" + connection.getRequestId() + ":declined", "Gia sư đã từ chối yêu cầu kết nối",
                    tutorName + " đã từ chối yêu cầu kết nối của bạn. Lý do: " + message + " Bạn có thể chọn gia sư khác.",
                    LEARNER_DIRECT_PATH, connection.getLearner().getUser());
        }
        log.info("Tutor {} responded {} to direct connection request {}", tutorUser.getEmail(), action, requestId);
        return toDTO(connection, tutorUser);
    }

    // ------------------------------------------------------------------ học viên hủy

    @Override
    @Transactional
    public ConnectionRequestResponseDTO cancel(String learnerEmail, UUID requestId) {
        User user = userRepository.findByEmail(learnerEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin tài khoản"));
        ConnectionRequest connection = findDirectRequest(requestId);
        if (!connection.getLearner().getUser().getUserId().equals(user.getUserId())) {
            throw new AccessDeniedException("Bạn không có quyền hủy yêu cầu kết nối này");
        }
        // Hủy khi đang chờ gia sư, hoặc không chọn giờ khác sau khi gia sư đề nghị đổi giờ (giữ lý do của gia sư)
        boolean afterReschedule = connection.getStatus() == ConnectionRequestStatus.RESCHEDULE_REQUESTED;
        if (connection.getStatus() != ConnectionRequestStatus.PENDING && !afterReschedule) {
            throw new BadRequestException("Chỉ có thể hủy yêu cầu kết nối đang chờ gia sư phản hồi");
        }
        connection.setStatus(ConnectionRequestStatus.CANCELLED);
        connection.setRespondedAt(OffsetDateTime.now());
        connection = connectionRequestRepository.save(connection);
        if (afterReschedule) {
            notify("connection:" + connection.getRequestId() + ":reschedule-declined", "Học viên không đổi giờ học",
                    user.getFullName() + " không chọn giờ khác sau đề nghị đổi giờ của bạn nên yêu cầu kết nối đã đóng.",
                    TUTOR_DIRECT_PATH, connection.getTutor().getUser());
        } else {
            notify("connection:" + connection.getRequestId() + ":cancelled", "Học viên đã hủy yêu cầu kết nối",
                    user.getFullName() + " đã hủy yêu cầu kết nối" + courseSummary(connection) + " gửi tới bạn.",
                    TUTOR_DIRECT_PATH, connection.getTutor().getUser());
        }
        log.info("Learner {} cancelled direct connection request {}", user.getEmail(), requestId);
        return toDTO(connection, user);
    }

    // ------------------------------------------------------------------ tự hết hạn

    private static boolean isStaleDirect(ConnectionRequest cr, OffsetDateTime now) {
        return cr.getStatus() == ConnectionRequestStatus.PENDING
                && cr.getCreatedAt() != null
                && cr.getCreatedAt().isBefore(now.minusHours(BookingLimits.DIRECT_RESPONSE_HOURS));
    }

    private static final String NO_RESPONSE_REASON =
            "Tự động hết hạn vì gia sư chưa phản hồi trong " + BookingLimits.DIRECT_RESPONSE_HOURS + " giờ";

    /** Chuyển một yêu cầu đang chờ (đã được khóa dòng khi đọc) sang "Đã hết hạn" và báo hai bên. */
    private void expireDirect(ConnectionRequest cr, String reason, OffsetDateTime now) {
        cr.setStatus(ConnectionRequestStatus.EXPIRED);
        cr.setRespondedAt(now);
        cr.setResponseMessage(reason);
        connectionRequestRepository.save(cr);
        notify("connection:" + cr.getRequestId() + ":expired:learner", "Yêu cầu kết nối đã hết hạn",
                cr.getTutor().getUser().getFullName() + " chưa phản hồi kịp nên yêu cầu kết nối của bạn đã hết hạn. "
                        + "Bạn có thể gửi lại với tuần bắt đầu mới hoặc chọn gia sư khác.",
                LEARNER_DIRECT_PATH, cr.getLearner().getUser());
        notify("connection:" + cr.getRequestId() + ":expired:tutor", "Yêu cầu kết nối đã hết hạn",
                "Yêu cầu kết nối của " + cr.getLearner().getUser().getFullName() + " đã hết hạn vì chưa được phản hồi kịp.",
                TUTOR_DIRECT_PATH, cr.getTutor().getUser());
    }

    static final String NO_CLASS_REASON = "Tự hủy vì gia sư không tạo lớp học trong " + BookingLimits.CLASS_CREATE_HOURS
            + " giờ sau khi đồng ý kết nối";

    /** Kết nối đã đồng ý nhưng gia sư không tạo lớp kịp hạn: hủy (Đã hết hạn), nhả ca, báo cả hai bên. */
    private void cancelUncreatedClass(ConnectionRequest cr, OffsetDateTime now) {
        cr.setStatus(ConnectionRequestStatus.EXPIRED);
        cr.setRespondedAt(now);
        cr.setResponseMessage(NO_CLASS_REASON);
        connectionRequestRepository.save(cr);
        String learnerName = cr.getLearner().getUser().getFullName();
        String tutorName = cr.getTutor().getUser().getFullName();
        notify("connection:" + cr.getRequestId() + ":no-class:learner", "Kết nối đã bị hủy",
                tutorName + " chưa tạo lớp học trong " + BookingLimits.CLASS_CREATE_HOURS + " giờ sau khi đồng ý nên kết nối đã tự hủy. "
                        + "Bạn có thể gửi lại yêu cầu kết nối hoặc chọn gia sư khác.",
                LEARNER_DIRECT_PATH, cr.getLearner().getUser());
        notify("connection:" + cr.getRequestId() + ":no-class:tutor", "Kết nối đã bị hủy",
                "Bạn chưa tạo lớp học cho " + learnerName + " trong " + BookingLimits.CLASS_CREATE_HOURS
                        + " giờ sau khi đồng ý nên kết nối đã tự hủy và các ca đã được trả lại cho học viên khác đặt.",
                TUTOR_DIRECT_PATH, cr.getTutor().getUser());
    }

    @Override
    @Transactional
    public int expireStaleDirectRequests() {
        OffsetDateTime now = OffsetDateTime.now();
        // Các query dưới đây khóa dòng: yêu cầu vừa được gia sư đồng ý / học viên hủy thì không còn PENDING và bị bỏ qua.
        // 1) Gia sư chưa phản hồi quá DIRECT_RESPONSE_HOURS giờ
        java.util.Map<UUID, String> reasons = new java.util.LinkedHashMap<>();
        java.util.Map<UUID, ConnectionRequest> stale = new java.util.LinkedHashMap<>();
        for (ConnectionRequest cr : connectionRequestRepository.findByRequestTypeAndStatusAndCreatedAtBefore(
                ConnectionRequestType.DIRECT, ConnectionRequestStatus.PENDING, now.minusHours(BookingLimits.DIRECT_RESPONSE_HOURS))) {
            stale.put(cr.getRequestId(), cr);
            reasons.put(cr.getRequestId(), NO_RESPONSE_REASON);
        }
        // 2) Đã tới buổi học đầu tiên mà gia sư chưa phản hồi: không thể đồng ý nữa (thiếu buổi) → nhả chỗ các buổi còn lại ngay
        for (ConnectionRequest cr : connectionRequestRepository.findPendingDirectWithStartedSession()) {
            if (stale.putIfAbsent(cr.getRequestId(), cr) == null) {
                reasons.put(cr.getRequestId(), "Tự động hết hạn vì đã tới buổi học đầu tiên mà gia sư chưa phản hồi");
            }
        }
        for (ConnectionRequest cr : stale.values()) {
            expireDirect(cr, reasons.get(cr.getRequestId()), now);
        }
        // 3) Gia sư đề nghị đổi giờ mà học viên không chọn giờ khác trong RESCHEDULE_CHOICE_HOURS giờ → đóng, báo gia sư
        List<ConnectionRequest> noNewTime = connectionRequestRepository.findByRequestTypeAndStatusAndRespondedAtBefore(
                ConnectionRequestType.DIRECT, ConnectionRequestStatus.RESCHEDULE_REQUESTED,
                now.minusHours(BookingLimits.RESCHEDULE_CHOICE_HOURS));
        for (ConnectionRequest cr : noNewTime) {
            cr.setStatus(ConnectionRequestStatus.EXPIRED);
            cr.setRespondedAt(now);
            connectionRequestRepository.save(cr); // giữ lý do đổi giờ của gia sư
            notify("connection:" + cr.getRequestId() + ":reschedule-expired", "Học viên chưa chọn giờ khác",
                    cr.getLearner().getUser().getFullName() + " chưa chọn giờ khác trong " + BookingLimits.RESCHEDULE_CHOICE_HOURS
                            + " giờ sau đề nghị đổi giờ của bạn nên yêu cầu kết nối đã đóng.",
                    TUTOR_DIRECT_PATH, cr.getTutor().getUser());
        }
        if (!noNewTime.isEmpty()) {
            log.info("Closed {} reschedule-requested connection request(s) without a new time", noNewTime.size());
        }
        // 4) Gia sư đồng ý mà không tạo lớp trong CLASS_CREATE_HOURS giờ → hủy kết nối, trả các ca cho học viên khác đặt
        List<ConnectionRequest> noClass = connectionRequestRepository.findAcceptedDirectWithoutClassBefore(
                now.minusHours(BookingLimits.CLASS_CREATE_HOURS));
        for (ConnectionRequest cr : noClass) {
            cancelUncreatedClass(cr, now);
        }
        if (!noClass.isEmpty()) {
            log.info("Cancelled {} accepted direct connection(s) without a class after {} hours", noClass.size(),
                    BookingLimits.CLASS_CREATE_HOURS);
        }
        if (!stale.isEmpty()) {
            log.info("Auto-expired {} pending direct connection request(s)", stale.size());
        }
        return stale.size();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasUpcomingSessionsInSlot(UUID tutorId, Integer dayOfWeek, LocalTime startTime, LocalTime endTime) {
        if (tutorId == null || dayOfWeek == null || startTime == null || endTime == null) return false;
        return connectionRequestRepository.existsUpcomingSessionInWeeklySlot(tutorId, dayOfWeek, startTime, endTime);
    }

    // ------------------------------------------------------------------ hỗ trợ

    /**
     * Chuẩn hóa ca học viên gửi: thứ + giờ bắt đầu (mốc 30 phút); mỗi ca dài {@code sessionMinutes} phút
     * (thời lượng buổi của môn), kết thúc trong ngày và không chồng lên ca khác cùng ngày.
     */
    List<SlotRange> normalizeSlots(List<ConnectionSlotRequestDTO> slots, int sessionMinutes) {
        if (slots == null || slots.isEmpty()) {
            throw new BadRequestException("Vui lòng chọn ít nhất một ca học hằng tuần");
        }
        List<SlotRange> ranges = new ArrayList<>();
        for (ConnectionSlotRequestDTO s : slots) {
            if (s == null || s.getDayOfWeek() == null || s.getStartTime() == null) {
                throw new BadRequestException("Thông tin ca học chưa đầy đủ");
            }
            if (s.getDayOfWeek() < 1 || s.getDayOfWeek() > 7) {
                throw new BadRequestException("Thứ trong tuần của ca học không hợp lệ");
            }
            LocalTime start = s.getStartTime().withSecond(0).withNano(0);
            if (start.getMinute() % 30 != 0) {
                throw new BadRequestException("Giờ bắt đầu ca học phải là giờ chẵn hoặc giờ rưỡi");
            }
            if (start.isAfter(LocalTime.of(23, 0))) {
                throw new BadRequestException("Ca học phải bắt đầu trước 23:00");
            }
            // time không lưu được 24:00 nên ca phải kết thúc trước nửa đêm
            if (start.toSecondOfDay() / 60 + sessionMinutes >= 24 * 60) {
                throw new BadRequestException("Ca " + dayName(s.getDayOfWeek()) + " " + start.format(HH_MM)
                        + " dài " + sessionMinutes + " phút sẽ kết thúc sau nửa đêm. Vui lòng chọn giờ sớm hơn");
            }
            ranges.add(new SlotRange(s.getDayOfWeek(), start, start.plusMinutes(sessionMinutes)));
        }
        ranges.sort(Comparator.comparing(SlotRange::dayOfWeek).thenComparing(SlotRange::start));
        for (int i = 1; i < ranges.size(); i++) {
            SlotRange prev = ranges.get(i - 1);
            SlotRange cur = ranges.get(i);
            if (!prev.dayOfWeek().equals(cur.dayOfWeek())) continue;
            if (prev.start().equals(cur.start())) {
                throw new BadRequestException("Ca " + dayName(cur.dayOfWeek()) + " " + cur.start().format(HH_MM) + " bị chọn trùng");
            }
            if (prev.end().isAfter(cur.start())) {
                throw new BadRequestException("Ca " + prev.label() + " và " + cur.start().format(HH_MM) + "–" + cur.end().format(HH_MM)
                        + " bị chồng giờ. Các ca cùng ngày phải cách nhau ít nhất " + sessionMinutes + " phút");
            }
        }
        return ranges;
    }

    /** Gia sư bấm đồng ý: cả ca không được đè lên lịch đã chấp nhận của gia sư hoặc của học viên. */
    private void ensureSlotFreeForAccept(UUID tutorId, UUID learnerId, UUID excludeRequestId, SlotRange r) {
        SlotConflict c = slotConflict(tutorId, learnerId, excludeRequestId, r, today());
        if (c == null) return;
        throw new ConflictException(c.tutorText(r) + ". Hãy từ chối và đề nghị học viên chọn ca khác.");
    }

    /**
     * Ca hằng tuần bị lịch ĐÃ CHẤP NHẬN chiếm (yêu cầu kết nối đang chờ không tính).
     * Luôn so CẢ CA (giờ bắt đầu → giờ kết thúc); nối tiếp nhau (kết thúc đúng lúc ca kia bắt đầu) không tính là trùng.
     */
    enum SlotConflict {
        LOCKED, TUTOR_CLASS, LEARNER_CLASS, LEARNER_TAKEN;

        /** Báo cho học viên lúc gửi. */
        String learnerText(SlotRange r) {
            String when = r.label();
            return switch (this) {
                case LOCKED -> "Ca " + when + " gia sư đã nhận học viên khác. Vui lòng chọn giờ khác.";
                case TUTOR_CLASS -> "Ca " + when + " gia sư đã có lớp học. Vui lòng chọn giờ khác.";
                case LEARNER_CLASS -> "Ca " + when + " trùng lớp học hiện tại của bạn. Vui lòng chọn giờ khác.";
                case LEARNER_TAKEN -> "Ca " + when + " trùng ca bạn đã kết nối với gia sư khác. Vui lòng chọn giờ khác.";
            };
        }

        /** Cảnh báo trên thẻ yêu cầu và lỗi khi gia sư bấm đồng ý. */
        String tutorText(SlotRange r) {
            String when = r.label();
            return switch (this) {
                case LOCKED -> "Ca " + when + " trùng ca bạn đã nhận cho học viên khác";
                case TUTOR_CLASS -> "Ca " + when + " trùng lịch dạy lớp chính thức của bạn";
                case LEARNER_CLASS -> "Ca " + when + " trùng lịch học lớp chính thức hiện tại của học viên";
                case LEARNER_TAKEN -> "Ca " + when + " trùng ca học viên đã kết nối với gia sư khác";
            };
        }
    }

    /**
     * Loại trùng của ca hằng tuần {@code r} với lịch đã chấp nhận của gia sư hoặc học viên, hoặc null nếu còn trống.
     * Buổi học thử (buổi lẻ) không tính ở đây: chỉ đụng một tuần, lớp bắt đầu sau buổi đó là được (xem trialClashNote).
     */
    private SlotConflict slotConflict(UUID tutorId, UUID learnerId, UUID excludeRequestId, SlotRange r, LocalDate startDate) {
        if (slotRepository.existsLockedSlotOverlap(tutorId, excludeRequestId, r.dayOfWeek(), r.start(), r.end())) {
            return SlotConflict.LOCKED;
        }
        // Lịch học viên: ca đã được gia sư khác đồng ý, chưa mở lớp (giữ chỗ ngay từ lúc đồng ý)
        if (slotRepository.existsLearnerHeldSlotOverlap(learnerId, tutorId, excludeRequestId, r.dayOfWeek(), r.start(), r.end())) {
            return SlotConflict.LEARNER_TAKEN;
        }
        // Lịch lớp chính thức được kiểm theo NGÀY cụ thể (khóa học có số buổi, buổi dời / hủy riêng):
        // dùng buổi đầu tiên của ca hằng tuần này. class_schedules dùng quy ước 1 = Thứ Hai ... 7 = Chủ nhật.
        LocalDate first = firstOccurrence(startDate, r, LocalDateTime.now(VN_ZONE));
        int isoDow = r.dayOfWeek() == 1 ? 7 : r.dayOfWeek() - 1;
        var clash = trialBookingRepository.findClassScheduleClash(tutorId, learnerId, first, isoDow, r.start(), r.end());
        if (clash.isPresent()) {
            return "TUTOR".equals(clash.get()) ? SlotConflict.TUTOR_CLASS : SlotConflict.LEARNER_CLASS;
        }
        return null;
    }

    /**
     * Ghi chú khi ca hằng tuần đụng buổi học thử gia sư đã nhận, kể cả với chính học viên này (chỉ cảnh báo, không chặn):
     * "Ca Thứ hai 13:30–15:30 trùng buổi học thử ngày 01/12/2026, lớp nên bắt đầu sau ngày này". null nếu không đụng.
     */
    private String trialClashNote(UUID tutorId, SlotRange r) {
        // Tính từ hôm nay: buổi học thử hôm nay chưa kết thúc vẫn báo (truy vấn đã bỏ buổi đã kết thúc)
        String last = trialBookingRepository.findLastTrialClashFrom(tutorId, today(), r.dayOfWeek() - 1, r.start(), r.end());
        return last == null ? null : "Ca " + r.label() + " trùng buổi học thử bạn đã nhận ngày "
                + LocalDate.parse(last).format(DMY) + ", lớp nên bắt đầu sau ngày này";
    }

    /**
     * Học viên có buổi học thử ĐÃ CHỐT với gia sư khác rơi vào ca này (không chặn kết nối): báo gia sư nhận kết nối
     * ngày lớp bắt đầu được (tuần sau buổi học thử muộn nhất; lúc tạo lớp buổi đầu cũng không được đè lên buổi đó).
     * Ví dụ "Học viên Lan có lịch bận Thứ ba ngày 08/12 lúc 10:00. Nếu bạn đồng ý, lớp sẽ bắt đầu từ Thứ ba ngày 15/12."
     * Không nêu là học thử với gia sư nào (lịch riêng của học viên). null nếu không đụng.
     */
    private String learnerTrialNote(UUID learnerId, String learnerName, UUID tutorId, SlotRange r) {
        List<String> starts = trialBookingRepository.findLearnerConfirmedTrialsInSlot(
                learnerId, tutorId, r.dayOfWeek() - 1, r.start(), r.end());
        if (starts == null || starts.isEmpty()) return null;
        String day = dayName(r.dayOfWeek());
        String busy = starts.stream()
                .map(s -> day + " ngày " + LocalDate.parse(s.substring(0, 10)).format(DD_MM) + " lúc " + s.substring(11))
                .collect(java.util.stream.Collectors.joining(", "));
        LocalDate from = LocalDate.parse(starts.get(starts.size() - 1).substring(0, 10)).plusWeeks(1);
        return "Học viên " + (learnerName == null ? "" : learnerName + " ") + "có lịch bận " + busy
                + ". Nếu bạn đồng ý, lớp sẽ bắt đầu từ " + day + " ngày " + from.format(DD_MM) + ".";
    }

    /** Ca đã lưu; yêu cầu cũ chưa có giờ kết thúc thì tính 30 phút đầu. */
    private static SlotRange rangeOf(ConnectionRequestSlot slot) {
        LocalTime end = slot.getEndTime() != null ? slot.getEndTime() : slot.getStartTime().plusMinutes(30);
        return new SlotRange(slot.getDayOfWeek(), slot.getStartTime(), end);
    }

    /**
     * Cảnh báo cho gia sư trên yêu cầu đang chờ. blocked = có ca trùng lịch đã chấp nhận (đồng ý sẽ bị chặn);
     * chỉ đụng buổi học thử lẻ thì chỉ là ghi chú, vẫn đồng ý được.
     */
    record SlotWarning(String text, boolean blocked) {
        static final SlotWarning NONE = new SlotWarning(null, false);
    }

    /** Cảnh báo cho gia sư trên yêu cầu đang chờ: ca nào đã bị lịch đã chấp nhận chiếm / đụng học thử. */
    private SlotWarning slotWarningForTutor(ConnectionRequest cr) {
        if (cr.getStatus() != ConnectionRequestStatus.PENDING || cr.getSlots().isEmpty()) return SlotWarning.NONE;
        UUID tutorId = cr.getTutor().getTutorId();
        UUID learnerId = cr.getLearner().getLearnerId();
        List<String> issues = new ArrayList<>();
        List<String> trialNotes = new ArrayList<>();
        for (ConnectionRequestSlot slot : cr.getSlots()) {
            SlotRange r = rangeOf(slot);
            SlotConflict c = slotConflict(tutorId, learnerId, cr.getRequestId(), r, today());
            if (c != null) issues.add(c.tutorText(r));
            String note = trialClashNote(tutorId, r);
            if (note != null) trialNotes.add(note);
        }
        List<String> parts = new ArrayList<>();
        if (!issues.isEmpty()) parts.add(String.join("; ", issues) + ". Hãy trao đổi giờ khác với học viên hoặc từ chối.");
        if (!trialNotes.isEmpty()) parts.add(String.join("; ", trialNotes) + ".");
        String learnerName = cr.getLearner().getUser() == null ? null : cr.getLearner().getUser().getFullName();
        for (ConnectionRequestSlot slot : cr.getSlots()) {
            String note = learnerTrialNote(learnerId, learnerName, tutorId, rangeOf(slot));
            if (note != null) parts.add(note);
        }
        return parts.isEmpty() ? SlotWarning.NONE : new SlotWarning(String.join(" ", parts), !issues.isEmpty());
    }

    private static LocalDate today() {
        return LocalDate.now(VN_ZONE);
    }

    /** Ngày diễn ra buổi đầu tiên của ca hằng tuần, tính từ startDate và chưa qua thời điểm hiện tại. */
    static LocalDate firstOccurrence(LocalDate startDate, SlotRange r, LocalDateTime now) {
        // 1 = Chủ nhật ... 7 = Thứ Bảy  →  DayOfWeek (1 = Thứ Hai ... 7 = Chủ nhật)
        DayOfWeek target = DayOfWeek.of(r.dayOfWeek() == 1 ? 7 : r.dayOfWeek() - 1);
        LocalDate d = startDate.with(TemporalAdjusters.nextOrSame(target));
        if (!d.atTime(r.start()).isAfter(now)) d = d.plusWeeks(1);
        return d;
    }

    private static final DateTimeFormatter DD_MM = DateTimeFormatter.ofPattern("dd/MM");

    // ------------------------------------------------------------------ thông báo

    /** Trang mở từ thông báo: tab Kết nối trực tiếp của gia sư / của học viên. */
    static final String TUTOR_DIRECT_PATH = "/tutor/connections?tab=direct";
    static final String LEARNER_DIRECT_PATH = "/pages/learner-requests/?tab=direct";
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private void notify(String eventKey, String title, String content, String path, User recipient) {
        notifyAs("CONNECTION", eventKey, title, content, path, recipient);
    }

    /** Gửi thông báo cho một người; lỗi tạo thông báo không làm hỏng nghiệp vụ (NotificationEvents tự ghi log). */
    private void notifyAs(String type, String eventKey, String title, String content, String path, User recipient) {
        if (notificationEvents == null || recipient == null || recipient.getUserId() == null) return;
        notificationEvents.publish(eventKey, type, title, content, path, List.of(recipient.getUserId()));
    }

    /** Ví dụ: "Thứ hai 19:00–20:30, Thứ năm 19:00–20:30" (theo ca hằng tuần của yêu cầu). */
    private static String slotSummary(ConnectionRequest cr) {
        return cr.getSlots().stream()
                .map(s -> dayName(s.getDayOfWeek()) + " " + s.getStartTime().format(HH_MM)
                        + (s.getEndTime() != null ? "–" + s.getEndTime().format(HH_MM) : ""))
                .collect(java.util.stream.Collectors.joining(", "));
    }

    /** Ví dụ: " 8 buổi, bắt đầu 17/11/2026"; rỗng với yêu cầu kiểu cũ chỉ có ca hằng tuần. */
    private static String courseSummary(ConnectionRequest cr) {
        if (cr.getSessions().isEmpty()) return "";
        return " " + cr.getSessions().size() + " buổi, bắt đầu " + cr.getSessions().get(0).getSessionDate().format(DMY);
    }

    private static String sessionLabel(PlannedSession s) {
        return dayName(s.dayOfWeek()) + " " + s.date().format(DD_MM) + " " + s.start().format(HH_MM) + "–" + s.end().format(HH_MM);
    }

    /** Gia sư bấm đồng ý: các buổi CHƯA diễn ra không được trùng những gì gia sư đã xác nhận. */
    private void ensureSessionsFreeForAccept(ConnectionRequest connection, UUID learnerId) {
        LocalDateTime now = LocalDateTime.now(VN_ZONE);
        // Đã có buổi bắt đầu trong lúc chờ duyệt → không cho đồng ý (học viên sẽ nhận ít buổi hơn số đã đăng ký).
        // Gia sư từ chối, học viên gửi lại yêu cầu với tuần bắt đầu mới.
        connection.getSessions().stream()
                .filter(s -> !s.getSessionDate().atTime(s.getStartTime()).isAfter(now))
                .findFirst()
                .ifPresent(started -> {
                    throw new BadRequestException("Buổi " + sessionLabel(new PlannedSession(started.getSessionDate(),
                            ConnectionSchedulePlanner.dayOfWeekOf(started.getSessionDate()), started.getStartTime(), started.getEndTime()))
                            + " trong yêu cầu này đã qua. Hãy từ chối để học viên gửi lại yêu cầu với tuần bắt đầu mới.");
                });
        List<PlannedSession> upcoming = connection.getSessions().stream()
                .map(s -> new PlannedSession(s.getSessionDate(), ConnectionSchedulePlanner.dayOfWeekOf(s.getSessionDate()),
                        s.getStartTime(), s.getEndTime()))
                .toList();
        BusyIndex busy = busyLoader.load(connection.getTutor().getTutorId(), learnerId, connection.getRequestId(),
                today(), upcoming.get(upcoming.size() - 1).date());
        for (PlannedSession s : upcoming) {
            busy.conflictOf(s).ifPresent(kind -> {
                throw new ConflictException("Buổi " + sessionLabel(s) + " " + kind.tutorText()
                        + ". Hãy từ chối và đề nghị học viên chọn tuần bắt đầu hoặc ca khác.");
            });
        }
    }

    /**
     * Học viên vừa được một gia sư nhận: ca vừa nhận thành lịch bận của học viên. Các yêu cầu ĐANG CHỜ của học viên với
     * GIA SƯ KHÁC trùng giờ không thể diễn ra nữa → tự chuyển "Đã hủy" (gia sư đồng ý trước thì được), báo từng gia sư
     * bị hủy và gửi học viên MỘT thông báo gộp. Gồm yêu cầu kết nối đang chờ và buổi học thử ĐANG CHỜ DUYỆT
     * (học thử đã chốt được giữ: lớp chỉ bắt đầu sau buổi đó).
     * Yêu cầu kiểu cũ so theo buổi cụ thể; kiểu mới so theo ca hằng tuần (cùng thứ, giờ đè lên nhau, nối tiếp không tính).
     */
    private void cancelLearnerConflictingPending(ConnectionRequest accepted, User actor, OffsetDateTime now) {
        List<ConnectionRequestSession> taken = accepted.getSessions();
        List<SlotRange> takenSlots = taken.isEmpty()
                ? accepted.getSlots().stream().map(ConnectionRequestServiceImpl::rangeOf).toList() : List.of();
        if (taken.isEmpty() && takenSlots.isEmpty()) return;
        UUID learnerId = accepted.getLearner().getLearnerId();
        UUID tutorId = accepted.getTutor().getTutorId();
        User learnerUser = accepted.getLearner().getUser();
        String learnerName = learnerUser != null ? learnerUser.getFullName() : "Học viên";
        List<String> cancelledForLearner = new ArrayList<>();

        int cancelledRequests = 0;
        for (ConnectionRequest other : connectionRequestRepository.findByLearnerLearnerIdAndRequestTypeAndStatus(
                learnerId, ConnectionRequestType.DIRECT, ConnectionRequestStatus.PENDING)) {
            if (other.getRequestId().equals(accepted.getRequestId()) || other.getTutor().getTutorId().equals(tutorId)) continue;
            boolean clash = taken.isEmpty()
                    ? other.getSlots().stream().map(ConnectionRequestServiceImpl::rangeOf).anyMatch(s -> takenSlots.stream()
                            .anyMatch(t -> t.dayOfWeek().equals(s.dayOfWeek())
                                    && ConnectionSchedulePlanner.overlapsTimes(s.start(), s.end(), t.start(), t.end())))
                    : other.getSessions().stream().anyMatch(s -> taken.stream().anyMatch(t ->
                            t.getSessionDate().equals(s.getSessionDate())
                                    && ConnectionSchedulePlanner.overlapsTimes(s.getStartTime(), s.getEndTime(), t.getStartTime(), t.getEndTime())));
            if (!clash) continue;
            other.setStatus(ConnectionRequestStatus.CANCELLED);
            other.setRespondedAt(now);
            other.setResponseMessage("Tự động hủy vì học viên đã tìm được gia sư khác cho ca này");
            connectionRequestRepository.save(other);
            notify("connection:" + other.getRequestId() + ":auto-cancelled", "Yêu cầu kết nối đã tự hủy",
                    learnerName + " đã tìm được gia sư cho ca này nên yêu cầu gửi bạn đã tự hủy. Khung giờ này của bạn đã trống lại.",
                    TUTOR_DIRECT_PATH, other.getTutor().getUser());
            cancelledForLearner.add("yêu cầu gửi gia sư " + tutorName(other.getTutor()));
            cancelledRequests++;
        }

        int cancelledTrials = 0;
        for (TrialBooking trial : trialBookingRepository.findByLearnerLearnerIdAndBookingStatusIn(
                learnerId, List.of(TrialBookingStatus.PENDING))) {
            if (trial.getTutor().getTutorId().equals(tutorId) || trial.getScheduledStartTime() == null) continue;
            var start = trial.getScheduledStartTime().atZoneSameInstant(VN_ZONE);
            var end = (trial.getScheduledEndTime() != null ? trial.getScheduledEndTime() : trial.getScheduledStartTime().plusMinutes(30))
                    .atZoneSameInstant(VN_ZONE);
            if (!end.toOffsetDateTime().isAfter(now)) continue; // buổi đã qua giờ: tác vụ nền tự xử lý
            LocalTime endTime = end.toLocalDate().isAfter(start.toLocalDate()) ? LocalTime.MAX : end.toLocalTime();
            int trialDow = ConnectionSchedulePlanner.dayOfWeekOf(start.toLocalDate());
            boolean clash = taken.isEmpty()
                    ? takenSlots.stream().anyMatch(t -> t.dayOfWeek() == trialDow
                            && ConnectionSchedulePlanner.overlapsTimes(start.toLocalTime(), endTime, t.start(), t.end()))
                    : taken.stream().anyMatch(t -> t.getSessionDate().equals(start.toLocalDate())
                            && ConnectionSchedulePlanner.overlapsTimes(start.toLocalTime(), endTime, t.getStartTime(), t.getEndTime()));
            if (!clash) continue;
            trial.setBookingStatus(TrialBookingStatus.CANCELLED);
            ConnectionRequest trialConnection = trial.getConnectionRequest();
            if (trialConnection != null && trialConnection.getStatus() == ConnectionRequestStatus.PENDING) {
                trialConnection.setStatus(ConnectionRequestStatus.CANCELLED);
                trialConnection.setRespondedAt(now);
            }
            trialBookingRepository.save(trial);
            trialBookingHistoryRepository.save(TrialBookingHistory.builder()
                    .trialBooking(trial)
                    .changedByUser(actor)
                    .previousStatus(TrialBookingStatus.PENDING)
                    .newStatus(TrialBookingStatus.CANCELLED)
                    .changeReason("Tự động hủy vì học viên đã tìm được gia sư khác cho giờ này")
                    .build());
            notifyAs("TRIAL", "trial:" + trial.getBookingId() + ":auto-cancelled", "Yêu cầu học thử đã tự hủy",
                    learnerName + " đã tìm được gia sư cho giờ này nên yêu cầu học thử lúc "
                            + start.format(DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy"))
                            + " đã tự hủy. Khung giờ này của bạn đã trống lại.",
                    "/tutor/connections", trial.getTutor().getUser());
            cancelledForLearner.add("buổi học thử với gia sư " + tutorName(trial.getTutor()) + " lúc "
                    + start.format(DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM")));
            cancelledTrials++;
        }
        if (!cancelledForLearner.isEmpty() && learnerUser != null) {
            String list = String.join(", ", cancelledForLearner);
            notify("connection:" + accepted.getRequestId() + ":auto-cancel-summary", "Các yêu cầu cùng giờ đã tự hủy",
                    "Gia sư " + tutorName(accepted.getTutor()) + " đã nhận bạn ca " + slotSummary(accepted) + ". "
                            + Character.toUpperCase(list.charAt(0)) + list.substring(1) + " cùng giờ đã tự hủy.",
                    LEARNER_DIRECT_PATH, learnerUser);
        }
        if (cancelledRequests + cancelledTrials > 0) {
            log.info("Connection {} accepted: auto-cancelled {} pending request(s) and {} pending trial(s) of learner {} with other tutors",
                    accepted.getRequestId(), cancelledRequests, cancelledTrials, learnerId);
        }
    }

    private static String tutorName(Tutor tutor) {
        return tutor != null && tutor.getUser() != null && tutor.getUser().getFullName() != null
                ? tutor.getUser().getFullName() : "(chưa có tên)";
    }

    /**
     * Đã kết nối trực tiếp: buổi học thử giữa hai người còn CHỜ DUYỆT không còn cần thiết → chuyển "Đã hủy".
     * Buổi gia sư đã đồng ý (CONFIRMED / RESCHEDULED) là lời hẹn đã chốt nên giữ nguyên.
     */
    private void cancelOpenTrials(ConnectionRequest accepted, User tutorUser, OffsetDateTime now) {
        List<TrialBooking> open = trialBookingRepository.findByTutorTutorIdAndLearnerLearnerIdAndBookingStatusIn(
                accepted.getTutor().getTutorId(), accepted.getLearner().getLearnerId(),
                List.of(TrialBookingStatus.PENDING));
        for (TrialBooking trial : open) {
            TrialBookingStatus previous = trial.getBookingStatus();
            trial.setBookingStatus(TrialBookingStatus.CANCELLED);
            ConnectionRequest trialConnection = trial.getConnectionRequest();
            if (trialConnection != null && trialConnection.getStatus() == ConnectionRequestStatus.PENDING) {
                trialConnection.setStatus(ConnectionRequestStatus.CANCELLED);
                trialConnection.setRespondedAt(now);
            }
            trialBookingRepository.save(trial);
            trialBookingHistoryRepository.save(TrialBookingHistory.builder()
                    .trialBooking(trial)
                    .changedByUser(tutorUser)
                    .previousStatus(previous)
                    .newStatus(TrialBookingStatus.CANCELLED)
                    .changeReason("Tự động hủy vì gia sư đã đồng ý kết nối trực tiếp với học viên")
                    .build());
        }
        if (!open.isEmpty()) {
            log.info("Cancelled {} open trial(s) after direct connection {} was accepted", open.size(), accepted.getRequestId());
        }
    }

    /** Đọc yêu cầu kết nối và khóa dòng tới hết transaction (respond / cancel không cùng lọt qua bước kiểm tra PENDING). */
    private ConnectionRequest findDirectRequest(UUID requestId) {
        ConnectionRequest connection = connectionRequestRepository.findLockedById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy yêu cầu kết nối"));
        if (connection.getRequestType() != ConnectionRequestType.DIRECT) {
            throw new ResourceNotFoundException("Không tìm thấy yêu cầu kết nối");
        }
        return connection;
    }

    /**
     * Khóa theo gia sư tới hết transaction. Lỗi phải ném ra: PostgreSQL đã hủy transaction sau lệnh lỗi,
     * chạy tiếp như đã khóa chỉ gây lỗi khó hiểu ở lệnh sau và mất tác dụng chống trùng lịch.
     */
    private void lockTutor(UUID tutorId) {
        if (jdbcTemplate == null || tutorId == null) return;
        jdbcTemplate.execute("SELECT pg_advisory_xact_lock(" + Math.abs(tutorId.getMostSignificantBits()) + ")");
    }

    private static boolean hasRole(User user, String role) {
        return user.getRole() != null && role.equalsIgnoreCase(user.getRole().getRoleName());
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }

    private static String composeInitialMessage(String level, String goals, String message) {
        StringBuilder sb = new StringBuilder("[Hình thức: Kết nối trực tiếp, không học thử]");
        if (level != null) sb.append("\n[Trình độ: ").append(level).append("]");
        if (goals != null) sb.append("\n[Mục tiêu: ").append(goals).append("]");
        if (message != null) sb.append("\n").append(message);
        return sb.toString();
    }

    private static String extractTag(String text, String tag) {
        if (text == null) return null;
        String marker = "[" + tag + ": ";
        int start = text.indexOf(marker);
        if (start < 0) return null;
        start += marker.length();
        int end = text.indexOf("]", start);
        return end > start ? text.substring(start, end).trim() : null;
    }

    private static String stripTags(String text) {
        if (text == null) return null;
        String clean = text.replaceAll("\\[(Hình thức|Trình độ|Mục tiêu):[^\\]]*\\]", "").trim();
        return clean.isEmpty() ? null : clean;
    }

    static String dayName(int dayOfWeek) {
        return switch (dayOfWeek) {
            case 1 -> "Chủ nhật";
            case 2 -> "Thứ hai";
            case 3 -> "Thứ ba";
            case 4 -> "Thứ tư";
            case 5 -> "Thứ năm";
            case 6 -> "Thứ sáu";
            case 7 -> "Thứ bảy";
            default -> "Thứ " + dayOfWeek;
        };
    }

    private ConnectionRequestResponseDTO toDTO(ConnectionRequest cr, User viewer) {
        boolean viewerIsLearner = cr.getLearner().getUser().getUserId().equals(viewer.getUserId());
        SlotWarning warning = viewerIsLearner ? SlotWarning.NONE : slotWarningForTutor(cr);
        User partner = viewerIsLearner ? cr.getTutor().getUser() : cr.getLearner().getUser();

        String statusLabel = switch (cr.getStatus()) {
            case PENDING -> viewerIsLearner ? "Chờ gia sư xác nhận" : "Chờ bạn xác nhận";
            case ACCEPTED -> "Đã kết nối";
            case DECLINED -> viewerIsLearner ? "Gia sư đã từ chối" : "Đã từ chối";
            case CANCELLED -> "Đã hủy";
            case EXPIRED -> "Đã hết hạn";
            case RESCHEDULE_REQUESTED -> viewerIsLearner ? "Gia sư đề nghị đổi giờ" : "Đã đề nghị đổi giờ";
            case COMPLETED -> "Đã kết thúc";
        };
        // Liên hệ: gia sư xem của học viên (trừ khi đã từ chối / hủy / hết hạn); học viên xem của gia sư khi gia sư đã đồng ý
        var contact = com.kizuna.features.booking.service.ContactShare.Contact.NONE;
        boolean closed = cr.getStatus() == ConnectionRequestStatus.DECLINED || cr.getStatus() == ConnectionRequestStatus.CANCELLED
                || cr.getStatus() == ConnectionRequestStatus.EXPIRED;
        if (!closed && !viewerIsLearner) {
            contact = com.kizuna.features.booking.service.ContactShare.learnerContact(cr, cr.getLearner().getUser());
        } else if (!closed && (cr.getStatus() == ConnectionRequestStatus.ACCEPTED || cr.getStatus() == ConnectionRequestStatus.COMPLETED)) {
            contact = com.kizuna.features.booking.service.ContactShare.tutorContact(cr.getTutor());
        }

        List<ConnectionRequestResponseDTO.SlotView> slots = cr.getSlots().stream()
                .map(s -> ConnectionRequestResponseDTO.SlotView.builder()
                        .slotId(s.getSlotId())
                        .dayOfWeek(s.getDayOfWeek())
                        .dayName(dayName(s.getDayOfWeek()))
                        .startTime(s.getStartTime().format(HH_MM))
                        // Trống tới khi gia sư đồng ý và chọn độ dài ca
                        .endTime(s.getEndTime() != null ? s.getEndTime().format(HH_MM) : null)
                        .durationMinutes(s.getEndTime() != null
                                ? (int) Duration.between(s.getStartTime(), s.getEndTime()).toMinutes() : null)
                        .build())
                .toList();

        return ConnectionRequestResponseDTO.builder()
                .requestId(cr.getRequestId())
                .tutorId(cr.getTutor().getTutorId())
                .tutorName(cr.getTutor().getUser().getFullName())
                .learnerId(cr.getLearner().getLearnerId())
                .partnerId(partner.getUserId())
                .partnerName(partner.getFullName() != null ? partner.getFullName() : partner.getEmail())
                .partnerAvatarUrl(partner.getAvatarUrl())
                .partnerRole(viewerIsLearner ? "Gia sư" : "Học viên")
                .learningMode(cr.getLearningMode())
                .locationDetails(cr.getLocationDetails())
                .slots(slots)
                .sessions(cr.getSessions().stream()
                        .map(s -> ConnectionRequestResponseDTO.SessionView.builder()
                                .date(s.getSessionDate())
                                .dayOfWeek(ConnectionSchedulePlanner.dayOfWeekOf(s.getSessionDate()))
                                .dayName(dayName(ConnectionSchedulePlanner.dayOfWeekOf(s.getSessionDate())))
                                .startTime(s.getStartTime().format(HH_MM))
                                .endTime(s.getEndTime().format(HH_MM))
                                .build())
                        .toList())
                .totalSessions(cr.getSessions().isEmpty() ? null : cr.getSessions().size())
                .startDate(cr.getSessions().isEmpty() ? null : cr.getSessions().get(0).getSessionDate())
                .endDate(cr.getSessions().isEmpty() ? null : cr.getSessions().get(cr.getSessions().size() - 1).getSessionDate())
                .currentLevel(extractTag(cr.getInitialMessage(), "Trình độ"))
                .learningGoals(extractTag(cr.getInitialMessage(), "Mục tiêu"))
                .initialMessage(stripTags(cr.getInitialMessage()))
                .responseMessage(cr.getResponseMessage())
                .status(cr.getStatus().name())
                .statusLabel(statusLabel)
                .createdAt(cr.getCreatedAt())
                .respondedAt(cr.getRespondedAt())
                .slotWarning(warning.text())
                .slotBlocked(warning.blocked())
                .partnerEmail(contact.email())
                .partnerPhone(contact.phone())
                .build();
    }

    /** Khoảng giờ của một ca hằng tuần (dayOfWeek: 1 = Chủ nhật ... 7 = Thứ Bảy). */
    record SlotRange(Integer dayOfWeek, LocalTime start, LocalTime end) {
        String label() {
            return dayName(dayOfWeek) + " " + start.format(HH_MM) + "–" + end.format(HH_MM);
        }
    }
}
