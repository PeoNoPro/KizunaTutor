package com.kizuna.features.classroom;

import com.kizuna.core.entity.Learner;
import com.kizuna.core.entity.Tutor;
import com.kizuna.core.repository.LearnerRepository;
import com.kizuna.features.classroom.dto.ClassroomCourseRequest;
import com.kizuna.features.classroom.entity.ClassExtraSession;
import com.kizuna.features.classroom.entity.ClassSchedule;
import com.kizuna.features.classroom.entity.ClassSessionChange;
import com.kizuna.features.classroom.entity.LearningSpace;
import com.kizuna.features.classroom.entity.LearningSpaceStatus;
import com.kizuna.features.classroom.exception.ClassroomException;
import com.kizuna.features.classroom.repository.ClassExtraSessionRepository;
import com.kizuna.features.classroom.repository.ClassScheduleRepository;
import com.kizuna.features.classroom.repository.ClassSessionChangeRepository;
import com.kizuna.features.classroom.repository.LearningMaterialRepository;
import com.kizuna.features.classroom.repository.LearningSpaceRepository;
import com.kizuna.features.classroom.service.impl.ClassroomServiceImpl;
import com.kizuna.features.classroom.util.ClassScheduleRules;
import com.kizuna.features.classroom.util.ClassSessionCalendar;
import com.kizuna.features.payment.entity.TutorMembershipStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kizuna.features.classroom.ClassroomTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Sửa khóa học (ngày bắt đầu / tổng số buổi) không được làm biến mất buổi đã dời hoặc buổi học thêm sắp tới.
 * "Bây giờ" cố định: Thứ Tư 18/11/2026 10:00 (giờ Việt Nam). Lớp học Thứ Hai 08:00–09:00.
 */
class CourseKeptSessionsTest {

    private static final ZoneId VN = ClassScheduleRules.VN_ZONE;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 18, 10, 0);

    private LearningSpaceRepository spaces;
    private ClassroomServiceImpl service;
    private Tutor tutor;
    private Learner learner;
    private LearningSpace space;
    private final List<ClassSchedule> slots = new ArrayList<>();
    private final List<ClassSessionChange> changes = new ArrayList<>();
    private final List<ClassExtraSession> extras = new ArrayList<>();

    @BeforeEach
    void setUp() {
        spaces = mock(LearningSpaceRepository.class);
        ClassScheduleRepository schedules = mock(ClassScheduleRepository.class);
        ClassSessionChangeRepository changeRepo = mock(ClassSessionChangeRepository.class);
        ClassExtraSessionRepository extraRepo = mock(ClassExtraSessionRepository.class);
        when(schedules.findBySpace_SpaceIdIn(any())).thenAnswer(inv -> List.copyOf(slots));
        when(changeRepo.findBySchedule_Space_SpaceIdIn(any())).thenAnswer(inv -> List.copyOf(changes));
        when(extraRepo.findBySpace_SpaceIdIn(any())).thenAnswer(inv -> List.copyOf(extras));
        ClassSessionCalendar calendar = new ClassSessionCalendar(spaces, schedules, changeRepo, extraRepo);
        Clock clock = Clock.fixed(NOW.atZone(VN).toInstant(), VN);
        service = new ClassroomServiceImpl(spaces, mock(LearningMaterialRepository.class), mock(LearnerRepository.class),
                schedules, new ClassScheduleRules(schedules, calendar), calendar, clock);
        when(spaces.save(any(LearningSpace.class))).thenAnswer(inv -> inv.getArgument(0));

        tutor = tutor(TutorMembershipStatus.PREMIUM);
        learner = learner();
        space = space(tutor, learner, LearningSpaceStatus.ACTIVE);
        when(spaces.findWithParticipantsBySpaceId(space.getSpaceId())).thenReturn(Optional.of(space));
    }

    private ClassSchedule monday(LocalDate from) {
        ClassSchedule s = ClassSchedule.builder().scheduleId(UUID.randomUUID()).space(space).dayOfWeek(1)
                .startTime(LocalTime.of(8, 0)).endTime(LocalTime.of(9, 0))
                .activeFrom(from.atStartOfDay(VN).toOffsetDateTime()).build();
        slots.add(s);
        return s;
    }

    private String fieldError(Runnable call, String field) {
        try {
            call.run();
        } catch (ClassroomException e) {
            assertThat(e.getFieldErrors()).containsKey(field);
            return e.getFieldErrors().get(field);
        }
        throw new AssertionError("Phải báo lỗi " + field);
    }

    @Test
    void reducingTotalCannotDropUpcomingExtraSession() {
        // Bắt đầu 02/11, đã học 02/11, 09/11, 16/11; buổi thêm Thứ Bảy 05/12 là buổi thứ 6
        space.setCourseStartDate(LocalDate.of(2026, 11, 2));
        space.setTotalSessions(10);
        monday(LocalDate.of(2026, 11, 2));
        extras.add(ClassExtraSession.builder().extraId(UUID.randomUUID()).space(space).sessionDate(LocalDate.of(2026, 12, 5))
                .startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(10, 0)).build());

        String error = fieldError(() -> service.updateCourse(asTutor(tutor), space.getSpaceId(),
                new ClassroomCourseRequest(null, 5)), "totalSessions");
        assertThat(error).contains("Buổi học thêm").contains("Thứ Bảy 05/12 09:00–10:00").contains("từ 6 buổi");
        assertThat(space.getTotalSessions()).isEqualTo(5); // chưa lưu (spaces.save không được gọi)
        verify(spaces, never()).save(any());

        space.setTotalSessions(10);
        service.updateCourse(asTutor(tutor), space.getSpaceId(), new ClassroomCourseRequest(null, 6));
        assertThat(space.getTotalSessions()).isEqualTo(6);
    }

    @Test
    void laterStartDateCannotDropMovedSession() {
        // Khóa chưa bắt đầu (23/11); buổi Thứ Hai 30/11 đã dời sang Thứ Ba 01/12
        space.setCourseStartDate(LocalDate.of(2026, 11, 23));
        space.setTotalSessions(8);
        ClassSchedule mon = monday(LocalDate.of(2026, 11, 23));
        changes.add(ClassSessionChange.builder().changeId(UUID.randomUUID()).schedule(mon)
                .originalDate(LocalDate.of(2026, 11, 30)).newDate(LocalDate.of(2026, 12, 1))
                .startTime(LocalTime.of(8, 0)).endTime(LocalTime.of(9, 0)).cancelled(false).build());

        String error = fieldError(() -> service.updateCourse(asTutor(tutor), space.getSpaceId(),
                new ClassroomCourseRequest(LocalDate.of(2026, 12, 7), 8)), "startDate");
        assertThat(error).contains("Buổi đã dời sang").contains("Thứ Ba 01/12 08:00–09:00").contains("không muộn hơn 30/11/2026");

        // Lần trước bị từ chối thì giao dịch được hoàn tác (ở đây đặt lại bằng tay)
        space.setCourseStartDate(LocalDate.of(2026, 11, 23));
        mon.setActiveFrom(LocalDate.of(2026, 11, 23).atStartOfDay(VN).toOffsetDateTime());
        service.updateCourse(asTutor(tutor), space.getSpaceId(), new ClassroomCourseRequest(LocalDate.of(2026, 11, 30), 8));
        assertThat(space.getCourseStartDate()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void changingStartDateKeepsLaterScheduleStart() {
        // Lịch Thứ Hai đổi sang Thứ Tư, áp dụng từ 07/12 (đợi qua buổi đã hủy riêng 30/11)
        space.setCourseStartDate(LocalDate.of(2026, 11, 23));
        space.setTotalSessions(8);
        ClassSchedule oldMon = monday(LocalDate.of(2026, 11, 23));
        OffsetDateTime switchAt = LocalDate.of(2026, 12, 7).atStartOfDay(VN).toOffsetDateTime();
        oldMon.setActiveUntil(switchAt);
        ClassSchedule wed = ClassSchedule.builder().scheduleId(UUID.randomUUID()).space(space).dayOfWeek(3)
                .startTime(LocalTime.of(8, 0)).endTime(LocalTime.of(9, 0)).activeFrom(switchAt).build();
        slots.add(wed);

        service.updateCourse(asTutor(tutor), space.getSpaceId(), new ClassroomCourseRequest(LocalDate.of(2026, 11, 25), 8));

        assertThat(oldMon.getActiveFrom()).isEqualTo(LocalDate.of(2026, 11, 25).atStartOfDay(VN).toOffsetDateTime());
        assertThat(wed.getActiveFrom()).isEqualTo(switchAt); // không bị kéo lên trùng tuần với lịch cũ
    }
}
