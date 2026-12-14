package com.kizuna.features.classroom.dto;

/** Học viên từ chối đề nghị đổi hình thức học: lý do bắt buộc, tối đa 1000 ký tự. */
public record ClassroomDeliveryDeclineRequest(String reason) {
}
