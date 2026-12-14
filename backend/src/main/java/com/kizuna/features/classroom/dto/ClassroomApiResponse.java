package com.kizuna.features.classroom.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

/**
 * Định dạng phản hồi chuẩn của API FE-06: {success, message, data, timestamp}.
 * code chỉ có khi lỗi cần giao diện xử lý riêng (vd: ACCOUNT_BLOCKED), các phản hồi khác không có trường này.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ClassroomApiResponse<T>(boolean success, String message, T data, OffsetDateTime timestamp, String code) {

    public static <T> ClassroomApiResponse<T> ok(String message, T data) {
        return new ClassroomApiResponse<>(true, message, data, OffsetDateTime.now(), null);
    }

    public static <T> ClassroomApiResponse<T> error(String message, T data) {
        return error(message, data, null);
    }

    public static <T> ClassroomApiResponse<T> error(String message, T data, String code) {
        return new ClassroomApiResponse<>(false, message, data, OffsetDateTime.now(), code);
    }
}
