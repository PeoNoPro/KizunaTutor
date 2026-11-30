package com.kizuna.features.auth.validation;

import com.kizuna.features.auth.dto.request.FirstTimePasswordChangeRequest;
import com.kizuna.features.auth.dto.request.RegisterRequest;
import com.kizuna.features.auth.dto.request.ResetPasswordRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthRequestValidationTest {

    private static Validator validator;

    private static class PasswordHolder {
        @NotBlank(message = "Mật khẩu không được để trống")
        @ValidPassword
        private final String password;

        PasswordHolder(String password) {
            this.password = password;
        }
    }

    @BeforeAll
    static void setUpValidator() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @Test
    void validPassword_passesValidation() {
        Set<ConstraintViolation<PasswordHolder>> violations =
                validator.validate(new PasswordHolder("Strong@123"));
        assertTrue(violations.isEmpty());
    }

    @Test
    void passwordTooShort_failsValidation() {
        Set<ConstraintViolation<PasswordHolder>> violations =
                validator.validate(new PasswordHolder("Ab1@xyz"));
        assertFalse(violations.isEmpty());
    }

    @Test
    void passwordTooLongChars_failsValidation() {
        String tooLong = "A".repeat(70) + "a1@";
        Set<ConstraintViolation<PasswordHolder>> violations =
                validator.validate(new PasswordHolder(tooLong));
        assertFalse(violations.isEmpty());
    }

    @Test
    void passwordExceeds72Utf8Bytes_failsValidation() {
        String multiByteTooLong = "Á".repeat(36) + "a1@"; // 36*2 + 3 = 75 UTF-8 bytes
        Set<ConstraintViolation<PasswordHolder>> violations =
                validator.validate(new PasswordHolder(multiByteTooLong));
        assertFalse(violations.isEmpty());
    }

    @Test
    void passwordWithWhitespace_failsValidation() {
        Set<ConstraintViolation<PasswordHolder>> violations =
                validator.validate(new PasswordHolder("Strong @123"));
        assertFalse(violations.isEmpty());
    }

    @Test
    void passwordMissingUppercase_failsValidation() {
        Set<ConstraintViolation<PasswordHolder>> violations =
                validator.validate(new PasswordHolder("strong@123"));
        assertFalse(violations.isEmpty());
    }

    @Test
    void passwordMissingLowercase_failsValidation() {
        Set<ConstraintViolation<PasswordHolder>> violations =
                validator.validate(new PasswordHolder("STRONG@123"));
        assertFalse(violations.isEmpty());
    }

    @Test
    void passwordMissingDigit_failsValidation() {
        Set<ConstraintViolation<PasswordHolder>> violations =
                validator.validate(new PasswordHolder("Strong@abc"));
        assertFalse(violations.isEmpty());
    }

    @Test
    void passwordMissingSpecialChar_failsValidation() {
        Set<ConstraintViolation<PasswordHolder>> violations =
                validator.validate(new PasswordHolder("Strong1234"));
        assertFalse(violations.isEmpty());
    }

    @Test
    void registerRequest_validVietnameseAndJapaneseNamesPass() {
        RegisterRequest req = RegisterRequest.builder()
                .fullName("Nguyễn Văn Ánh")
                .email("anh@example.com")
                .password("Strong@123")
                .confirmPassword("Strong@123")
                .role("ROLE_LEARNER")
                .build();
        assertTrue(validator.validate(req).isEmpty());

        RegisterRequest jpReq = RegisterRequest.builder()
                .fullName("田中 太郎")
                .email("tanaka@example.com")
                .password("Strong@123")
                .confirmPassword("Strong@123")
                .role("ROLE_TUTOR")
                .build();
        assertTrue(validator.validate(jpReq).isEmpty());
    }

    @Test
    void registerRequest_rejectsScriptTagOrDigitsInFullNameAndInvalidRole() {
        RegisterRequest xssName = RegisterRequest.builder()
                .fullName("<script>alert(1)</script>")
                .email("anh@example.com")
                .password("Strong@123")
                .confirmPassword("Strong@123")
                .build();
        assertFalse(validator.validate(xssName).isEmpty());

        RegisterRequest adminRole = RegisterRequest.builder()
                .fullName("Nguyễn Văn A")
                .email("anh@example.com")
                .password("Strong@123")
                .confirmPassword("Strong@123")
                .role("ROLE_ADMIN")
                .build();
        assertFalse(validator.validate(adminRole).isEmpty());
    }

    @Test
    void registerRequest_rejectsMismatchedOrMissingConfirmPassword() {
        RegisterRequest mismatch = RegisterRequest.builder()
                .fullName("Nguyễn Văn Ánh")
                .email("anh@example.com")
                .password("Strong@123")
                .confirmPassword("Different@123")
                .role("ROLE_LEARNER")
                .build();
        assertFalse(validator.validate(mismatch).isEmpty());

        RegisterRequest missingConfirm = RegisterRequest.builder()
                .fullName("Nguyễn Văn Ánh")
                .email("anh@example.com")
                .password("Strong@123")
                .role("ROLE_LEARNER")
                .build();
        assertFalse(validator.validate(missingConfirm).isEmpty());
    }

    @Test
    void resetAndFirstTimePasswordRequests_enforceValidPassword() {
        ResetPasswordRequest weakReset = ResetPasswordRequest.builder()
                .email("anh@example.com")
                .temporaryPassword("TempPass1")
                .newPassword("123456")
                .confirmPassword("123456")
                .build();
        assertFalse(validator.validate(weakReset).isEmpty());

        FirstTimePasswordChangeRequest weakFirstTime = FirstTimePasswordChangeRequest.builder()
                .currentPassword("TempPass1")
                .newPassword("abcdefgh")
                .confirmPassword("abcdefgh")
                .build();
        assertFalse(validator.validate(weakFirstTime).isEmpty());
    }
}
