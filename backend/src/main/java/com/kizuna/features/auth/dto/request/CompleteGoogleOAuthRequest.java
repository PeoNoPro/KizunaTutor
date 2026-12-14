package com.kizuna.features.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CompleteGoogleOAuthRequest {

    @NotBlank(message = "Thiếu mã phiên xác thực Google.")
    private String pendingToken;

    @NotBlank(message = "Vui lòng chọn vai trò Học viên hoặc Gia sư.")
    private String role;
}
