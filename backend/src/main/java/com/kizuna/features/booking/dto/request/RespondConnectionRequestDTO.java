package com.kizuna.features.booking.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

/**
 * Gia sư phản hồi yêu cầu kết nối trực tiếp: ACCEPT (đồng ý), RESCHEDULE (đề nghị đổi giờ) hoặc DECLINE (từ chối).
 * Độ dài ca và số buổi gia sư chốt khi tạo lớp (FE-06), không chọn ở đây.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RespondConnectionRequestDTO {

    @NotBlank(message = "Vui lòng chọn đồng ý, đề nghị đổi giờ hoặc từ chối yêu cầu kết nối")
    private String action;

    /** Lời nhắn khi đồng ý; lý do (bắt buộc) khi đề nghị đổi giờ hoặc từ chối. */
    @Size(max = 1000, message = "Lời nhắn tối đa 1000 ký tự")
    private String message;
}
