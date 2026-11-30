package com.kizuna.features.auth.dto.request;

import com.kizuna.features.auth.validation.ValidPassword;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegisterRequest {

    @NotBlank(message = "Họ và tên không được để trống")
    @Size(min = 2, max = 100, message = "Họ và tên phải có độ dài từ 2 đến 100 ký tự")
    @Pattern(regexp = "^[\\p{L}\\s'-]+$", message = "Họ và tên chỉ được chứa chữ cái, khoảng trắng, dấu '-' hoặc \"'\"")
    private String fullName;

    @NotBlank(message = "Địa chỉ email không được để trống")
    @Email(message = "Địa chỉ email không đúng định dạng")
    @Size(max = 255, message = "Địa chỉ email tối đa 255 ký tự")
    private String email;

    @NotBlank(message = "Mật khẩu không được để trống")
    @ValidPassword
    private String password;

    @NotBlank(message = "Vui lòng nhập lại mật khẩu")
    private String confirmPassword;

    @Builder.Default
    @Pattern(regexp = "^(ROLE_LEARNER|ROLE_TUTOR)$", message = "Vai trò đăng ký không hợp lệ")
    private String role = "ROLE_LEARNER";

    @Builder.Default
    private String targetJlpt = "N3";

    @AssertTrue(message = "Mật khẩu xác nhận không trùng khớp")
    public boolean isPasswordConfirmed() {
        if (password == null || confirmPassword == null) {
            return true;
        }
        return password.equals(confirmPassword);
    }
}
