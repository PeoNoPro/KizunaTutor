package com.kizuna.features.classroom.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.kizuna.features.classroom.entity.ClassSchedule;
import com.kizuna.features.classroom.util.ClassScheduleRules;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Một buổi hằng tuần của lớp.
 * @param startsFrom ngày lịch này bắt đầu áp dụng khi lịch được đổi nhưng phải đợi qua các buổi đã dời / hủy riêng của lịch cũ
 *                   (sau ngày bắt đầu khóa); null = đang áp dụng (hoặc áp dụng từ ngày bắt đầu khóa)
 */
public record ClassScheduleResponse(
        UUID scheduleId,
        int dayOfWeek,
        @JsonFormat(pattern = "HH:mm") LocalTime startTime,
        @JsonFormat(pattern = "HH:mm") LocalTime endTime,
        LocalDate startsFrom) {

    public ClassScheduleResponse(UUID scheduleId, int dayOfWeek, LocalTime startTime, LocalTime endTime) {
        this(scheduleId, dayOfWeek, startTime, endTime, null);
    }

    public static ClassScheduleResponse of(ClassSchedule s) {
        return new ClassScheduleResponse(s.getScheduleId(), s.getDayOfWeek(), s.getStartTime(), s.getEndTime(), startsFrom(s));
    }

    private static LocalDate startsFrom(ClassSchedule s) {
        OffsetDateTime from = s.getActiveFrom();
        if (from == null || !from.isAfter(OffsetDateTime.now(ClassScheduleRules.VN_ZONE))) return null;
        LocalDate day = from.atZoneSameInstant(ClassScheduleRules.VN_ZONE).toLocalDate();
        LocalDate courseStart = s.getSpace() == null ? null : s.getSpace().getCourseStartDate();
        if (courseStart != null && !day.isAfter(courseStart)) return null;
        // Buổi đầu tiên theo lịch này: ngày đúng thứ của lịch từ ngày bắt đầu áp dụng
        int shift = (s.getDayOfWeek() - day.getDayOfWeek().getValue() + 7) % 7;
        return day.plusDays(shift);
    }
}
