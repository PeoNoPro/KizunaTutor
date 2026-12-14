package com.kizuna.features.classroom.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.kizuna.features.classroom.entity.ClassSessionChange;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Xem trước khi gia sư đổi lịch cố định của một buổi hằng tuần (FE-06):
 * các buổi sắp tới của khung này đã được dời / hủy riêng sẽ được GIỮ NGUYÊN, lịch mới áp dụng từ tuần sau buổi cuối cùng.
 * @param applyFrom Thứ Hai của tuần lịch mới bắt đầu áp dụng; null = không có buổi nào dời / hủy riêng, lịch mới áp dụng ngay
 * @param changes các buổi dời / hủy riêng được giữ, theo ngày gốc
 */
public record KeptSessionChangesResponse(LocalDate applyFrom, List<Item> changes) {

    /** Một buổi đã dời (cancelled = false: sang newDate startTime–endTime) hoặc đã hủy (cancelled = true). */
    public record Item(LocalDate originalDate, LocalDate newDate,
                       @JsonFormat(pattern = "HH:mm") LocalTime startTime,
                       @JsonFormat(pattern = "HH:mm") LocalTime endTime,
                       boolean cancelled) {
        public static Item of(ClassSessionChange c) {
            return new Item(c.getOriginalDate(), c.getNewDate(), c.getStartTime(), c.getEndTime(), c.isCancelled());
        }
    }
}
