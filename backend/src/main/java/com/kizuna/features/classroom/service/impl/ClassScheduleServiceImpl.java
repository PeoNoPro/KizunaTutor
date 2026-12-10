package com.kizuna.features.classroom.service.impl;

import com.kizuna.features.classroom.dto.ClassScheduleRequest;
import com.kizuna.core.entity.User;
import com.kizuna.features.classroom.dto.ClassScheduleResponse;
import com.kizuna.features.classroom.dto.KeptSessionChangesResponse;
import com.kizuna.features.classroom.dto.TimetableEntryResponse;
import com.kizuna.features.classroom.entity.ClassExtraSession;
import com.kizuna.features.classroom.entity.ClassSchedule;
import com.kizuna.features.classroom.entity.ClassSessionChange;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.repository.ClassExtraSessionRepository;
import com.kizuna.features.classroom.repository.ClassScheduleRepository;
import com.kizuna.features.classroom.repository.ClassSessionChangeRepository;
import com.kizuna.features.classroom.repository.LearningSpaceRepository;
import com.kizuna.features.classroom.service.ClassScheduleService;
import com.kizuna.features.classroom.service.ClassroomService;
import com.kizuna.features.classroom.util.ClassScheduleRules;
import com.kizuna.features.classroom.util.ClassSessionCalendar;
import com.kizuna.features.classroom.util.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ClassScheduleServiceImpl implements ClassScheduleService {

    private final ClassroomService classroomService;
    private final ClassScheduleRepository scheduleRepository;
    private final ClassScheduleRules rules;
    private final LearningSpaceRepository spaceRepository;
    private final ClassSessionChangeRepository changeRepository;
    private final ClassExtraSessionRepository extraRepository;

    /** Thông báo cho học viên (FE-12). Không bắt buộc, nên test dựng service bằng tay vẫn chạy. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kizuna.features.classroom.service.ClassroomNotifier notifier;

    @Override
    @Transactional(readOnly = true)
    public List<TimetableEntryResponse> timetable(CurrentActor actor) {
        UUID tutorId = actor.isTutor() ? actor.tutor().getTutorId() : null;
        UUID learnerId = actor.isLearner() ? actor.learner().getLearnerId() : null;
        if (tutorId == null && learnerId == null) {
            throw ClassroomException.forbidden("Chức năng này chỉ dành cho gia sư và học viên.");
        }
        return scheduleRepository.findTimetable(tutorId, learnerId,
                        List.of(LearningSpaceStatus.ACTIVE))
                .stream()
                .map(s -> {
                    LearningSpace sp = s.getSpace();
                    User partner = actor.isTutor() ? sp.getLearner().getUser() : sp.getTutor().getUser();
                    return new TimetableEntryResponse(s.getScheduleId(), sp.getSpaceId(), sp.getTitle(),
                            partner == null ? null : partner.getFullName(), sp.getStatus(),
                            s.getDayOfWeek(), s.getStartTime(), s.getEndTime(), sp.getCreatedAt(),
                            sp.getLearningMode(), sp.getMeetingLink(), sp.getLocationDetails());
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ClassScheduleResponse> list(CurrentActor actor, UUID spaceId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        return scheduleRepository.findBySpace_SpaceIdOrderByDayOfWeekAscStartTimeAsc(space.getSpaceId())
                .stream().map(ClassScheduleResponse::of).toList();
    }

    @Override
    @Transactional
    public ClassScheduleResponse add(CurrentActor actor, UUID spaceId, ClassScheduleRequest request) {
        LearningSpace space = loadEditableSpace(actor, spaceId);
        ClassScheduleRules.validateSlot(request);
        ClassScheduleRules.requireStep(ClassScheduleRules.FIELD, request.startTime(), request.endTime());
        long weekly = scheduleRepository.countBySpace_SpaceId(space.getSpaceId());
        if (weekly >= ClassScheduleRules.MAX_SLOTS) {
            throw ClassroomException.fieldConflict(ClassScheduleRules.FIELD, "Mỗi lớp có tối đa " + ClassScheduleRules.MAX_SLOTS + " buổi học mỗi tuần.");
        }
        // Tổng số buổi của khóa không được ít hơn số buổi trong một tuần
        Integer total = space.getTotalSessions();
        if (total != null && weekly + 1 > total) {
            throw ClassroomException.fieldConflict(ClassScheduleRules.FIELD, "Khóa học có tổng " + total
                    + " buổi nên không thể có nhiều hơn " + total + " buổi mỗi tuần. Hãy tăng tổng số buổi của khóa trước.");
        }
        rules.ensureNoConflict(space.getTutor().getTutorId(), space.getLearner().getLearnerId(),
                space.getSpaceId(), null, effectiveFrom(space), List.of(request));
        // Buổi mới chỉ sinh ra các buổi từ bây giờ (và từ ngày bắt đầu khóa) trở đi
        ClassSchedule saved = scheduleRepository.save(ClassSchedule.builder()
                .space(space)
                .dayOfWeek(request.dayOfWeek())
                .startTime(request.startTime())
                .endTime(request.endTime())
                .activeFrom(ClassSessionCalendar.activeFromFor(space, now()))
                .build());
        if (notifier != null) notifier.scheduleAdded(space, saved.getScheduleId(), saved.getDayOfWeek(), saved.getStartTime(), saved.getEndTime());
        return ClassScheduleResponse.of(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public KeptSessionChangesResponse keptChanges(CurrentActor actor, UUID spaceId, UUID scheduleId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        if (!actor.isTutor() || !Objects.equals(actor.tutor().getTutorId(), space.getTutor().getTutorId())) {
            throw ClassroomException.forbidden("Chỉ gia sư của lớp mới được thay đổi lịch học.");
        }
        ClassSchedule schedule = scheduleRepository.findByScheduleIdAndSpace_SpaceId(scheduleId, space.getSpaceId())
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy buổi học trong lớp này."));
        List<ClassSessionChange> kept = upcomingChanges(schedule);
        return new KeptSessionChangesResponse(applyFromAfter(kept), kept.stream().map(KeptSessionChangesResponse.Item::of).toList());
    }

    @Override
    @Transactional
    public ClassScheduleResponse update(CurrentActor actor, UUID spaceId, UUID scheduleId, ClassScheduleRequest request) {
        LearningSpace space = loadEditableSpace(actor, spaceId);
        ClassSchedule schedule = scheduleRepository.findByScheduleIdAndSpace_SpaceId(scheduleId, space.getSpaceId())
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy buổi học trong lớp này."));
        ClassScheduleRules.validateSlot(request);
        // Giờ lẻ của buổi cũ giữ nguyên thì vẫn nhận; giờ mới phải theo nấc 30 phút
        ClassScheduleRules.requireStep(ClassScheduleRules.FIELD, request.startTime(), request.endTime(),
                schedule.getStartTime(), schedule.getEndTime());
        // Các buổi sắp tới đã dời / hủy riêng được giữ nguyên (đã báo học viên): lịch mới chỉ áp dụng từ tuần sau buổi cuối cùng
        LocalDate applyFrom = applyFromAfter(upcomingChanges(schedule));
        LocalDate checkFrom = effectiveFrom(space);
        if (applyFrom != null && applyFrom.isAfter(checkFrom)) checkFrom = applyFrom;
        rules.ensureNoConflict(space.getTutor().getTutorId(), space.getLearner().getLearnerId(),
                space.getSpaceId(), schedule.getScheduleId(), checkFrom, List.of(request));
        boolean slotChanged = !request.dayOfWeek().equals(schedule.getDayOfWeek())
                || !request.startTime().equals(schedule.getStartTime())
                || !request.endTime().equals(schedule.getEndTime());
        if (!slotChanged) return ClassScheduleResponse.of(schedule);
        int oldDay = schedule.getDayOfWeek();
        java.time.LocalTime oldStart = schedule.getStartTime(), oldEnd = schedule.getEndTime();

        OffsetDateTime now = now();
        if (applyFrom == null && schedule.getActiveFrom() != null && schedule.getActiveFrom().isAfter(now)) {
            // Chưa có buổi nào diễn ra theo lịch này và không có buổi dời / hủy riêng → sửa trực tiếp
            schedule.setDayOfWeek(request.dayOfWeek());
            schedule.setStartTime(request.startTime());
            schedule.setEndTime(request.endTime());
            ClassSchedule edited = scheduleRepository.save(schedule);
            if (notifier != null) notifier.scheduleChanged(space, edited.getScheduleId(), oldDay, oldStart, oldEnd,
                    request.dayOfWeek(), request.startTime(), request.endTime());
            return ClassScheduleResponse.of(edited);
        }
        // Lịch cũ giữ cho các buổi đã qua (và các tuần còn buổi dời / hủy riêng); lịch mới có hiệu lực từ lúc chuyển
        OffsetDateTime switchAt = applyFrom == null ? now : applyFrom.atStartOfDay(ClassScheduleRules.VN_ZONE).toOffsetDateTime();
        OffsetDateTime newFrom = ClassSessionCalendar.activeFromFor(space, now);
        if (switchAt.isAfter(newFrom)) newFrom = switchAt;
        schedule.setActiveUntil(switchAt);
        scheduleRepository.save(schedule);
        ClassSchedule replacement = scheduleRepository.save(ClassSchedule.builder()
                .space(space)
                .dayOfWeek(request.dayOfWeek())
                .startTime(request.startTime())
                .endTime(request.endTime())
                .activeFrom(newFrom)
                .build());
        LocalDate firstNewDate = applyFrom == null ? null : applyFrom.plusDays(request.dayOfWeek() - 1L);
        if (notifier != null) notifier.scheduleChanged(space, schedule.getScheduleId(), oldDay, oldStart, oldEnd,
                request.dayOfWeek(), request.startTime(), request.endTime(), firstNewDate);
        return ClassScheduleResponse.of(replacement);
    }

    /** Các lần dời / hủy riêng chưa tới của buổi hằng tuần này. */
    private List<ClassSessionChange> upcomingChanges(ClassSchedule schedule) {
        List<ClassSessionChange> list = changeRepository.findUpcomingOfSchedule(schedule.getScheduleId(),
                LocalDate.now(ClassScheduleRules.VN_ZONE));
        return list == null ? List.of() : list;
    }

    /** Thứ Hai của tuần ngay sau tuần có buổi dời / hủy riêng cuối cùng; null khi không có buổi nào. */
    public static LocalDate applyFromAfter(List<ClassSessionChange> kept) {
        LocalDate last = null;
        for (ClassSessionChange c : kept) {
            for (LocalDate d : new LocalDate[]{c.getOriginalDate(), c.getNewDate()}) {
                if (d != null && (last == null || d.isAfter(last))) last = d;
            }
        }
        return last == null ? null : last.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(1);
    }

    @Override
    @Transactional
    public void delete(CurrentActor actor, UUID spaceId, UUID scheduleId) {
        LearningSpace space = loadEditableSpace(actor, spaceId);
        ClassSchedule schedule = scheduleRepository.findByScheduleIdAndSpace_SpaceId(scheduleId, space.getSpaceId())
                .orElseThrow(() -> ClassroomException.notFound("Không tìm thấy buổi học trong lớp này."));
        if (scheduleRepository.countBySpace_SpaceId(space.getSpaceId()) <= 1) {
            throw ClassroomException.fieldConflict(ClassScheduleRules.FIELD,
                    "Lớp học cần ít nhất một buổi học mỗi tuần nên không thể xóa buổi cuối cùng. Bạn có thể sửa giờ của buổi này.");
        }
        // Xóa buổi hằng tuần ở mọi tuần từ bây giờ trở đi; các buổi đã diễn ra vẫn được giữ và tính vào khóa.
        // Tổng số buổi của khóa giữ nguyên nên lịch tự kéo dài thêm tuần để bù cho đủ.
        // Buổi sắp tới đã DỜI sang ngày khác (học viên đã được báo) được giữ: chuyển thành buổi học thêm cùng ngày giờ.
        // Buổi đã hủy riêng thì bỏ luôn (khung này không còn buổi nào nữa).
        OffsetDateTime now = now();
        List<ClassSessionChange> keptMoves = upcomingChanges(schedule).stream()
                .filter(c -> !c.isCancelled() && c.getNewDate() != null
                        && c.getNewDate().atTime(c.getEndTime()).atZone(ClassScheduleRules.VN_ZONE).toOffsetDateTime().isAfter(now))
                .toList();
        for (ClassSessionChange c : keptMoves) {
            extraRepository.save(ClassExtraSession.builder().space(space)
                    .sessionDate(c.getNewDate()).startTime(c.getStartTime()).endTime(c.getEndTime()).build());
        }
        changeRepository.deleteBySchedule_ScheduleIdAndOriginalDateGreaterThanEqual(schedule.getScheduleId(),
                LocalDate.now(ClassScheduleRules.VN_ZONE));
        if (schedule.getActiveFrom() != null && schedule.getActiveFrom().isAfter(now)) {
            scheduleRepository.delete(schedule);
        } else {
            schedule.setActiveUntil(now);
            scheduleRepository.save(schedule);
        }
        if (notifier != null) notifier.scheduleRemoved(space, schedule.getScheduleId(), schedule.getDayOfWeek(),
                schedule.getStartTime(), schedule.getEndTime(),
                keptMoves.stream().map(c -> new java.time.LocalDateTime[]{c.getNewDate().atTime(c.getStartTime()),
                        c.getNewDate().atTime(c.getEndTime())}).toList());
    }

    /** Ca thêm / sửa có hiệu lực từ ngày bắt đầu khóa học, hoặc từ hôm nay nếu khóa đã bắt đầu. */
    private static LocalDate effectiveFrom(LearningSpace space) {
        LocalDate today = LocalDate.now(ClassScheduleRules.VN_ZONE);
        LocalDate start = space.getCourseStartDate();
        return start != null && start.isAfter(today) ? start : today;
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ClassScheduleRules.VN_ZONE);
    }

    /** Chỉ gia sư của lớp và lớp đang hoạt động mới được thay đổi lịch (gia sư hết gói hội viên đã bị chặn ở CurrentUserResolver). */
    private LearningSpace loadEditableSpace(CurrentActor actor, UUID spaceId) {
        LearningSpace space = classroomService.loadAccessibleSpace(actor, spaceId);
        boolean isTutorOfSpace = actor.isTutor()
                && Objects.equals(actor.tutor().getTutorId(), space.getTutor().getTutorId());
        if (!isTutorOfSpace) {
            throw ClassroomException.forbidden("Chỉ gia sư của lớp mới được thay đổi lịch học.");
        }
        if (space.getStatus() != LearningSpaceStatus.ACTIVE) {
            throw ClassroomException.conflict("Lớp học không còn hoạt động nên không thể thay đổi lịch học.");
        }
        // Khóa lớp trước khi kiểm tra số buổi / trùng giờ để hai yêu cầu đồng thời không cùng lọt qua.
        spaceRepository.lockById(space.getSpaceId());
        return space;
    }
}
