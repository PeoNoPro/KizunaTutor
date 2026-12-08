package com.kizuna.features.auth.controller;

import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.core.security.JwtTokenProvider;
import com.kizuna.features.auth.dto.request.*;
import com.kizuna.features.auth.dto.response.GoogleOAuthPendingInfoResponse;
import com.kizuna.features.auth.dto.response.LoginResponse;
import com.kizuna.features.auth.dto.response.PendingRegistration;
import com.kizuna.features.auth.dto.response.UserSummaryDto;
import com.kizuna.features.auth.service.AuthService;
import com.kizuna.features.auth.service.EmailService;
import com.kizuna.features.auth.service.OtpService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final OtpService otpService;
    private final EmailService emailService;
    private final UserRepository userRepository;
    private final JwtTokenProvider jwtTokenProvider;

    @PostMapping("/register/send-otp")
    public ResponseEntity<Map<String, Object>> sendRegistrationOtp(@Valid @RequestBody RegisterRequest request) {
        authService.initiateRegistration(request);
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Mã xác thực OTP gồm 6 chữ số đã được gửi đến hộp thư Gmail của bạn.",
                "email", request.getEmail().trim().toLowerCase(),
                "expiresInSeconds", 300
        ));
    }

    @PostMapping("/register/verify-otp")
    public ResponseEntity<LoginResponse> verifyRegistrationOtp(@Valid @RequestBody VerifyOtpRequest request,
                                                               HttpServletResponse response) {
        LoginResponse loginResponse = authService.completeRegistration(request);

        if (response != null && loginResponse.getToken() != null) {
            Cookie cookie = new Cookie("access_token", loginResponse.getToken());
            cookie.setPath("/");
            cookie.setHttpOnly(true);
            cookie.setMaxAge(86400);
            response.addCookie(cookie);
        }

        return ResponseEntity.ok(loginResponse);
    }

    @PostMapping("/register/resend-otp")
    public ResponseEntity<Map<String, Object>> resendRegistrationOtp(@Valid @RequestBody ResendOtpRequest request) {
        String cleanEmail = request.getEmail().trim().toLowerCase();

        if (userRepository.findByEmail(cleanEmail).isPresent()) {
            throw new BadRequestException("Tài khoản này đã được kích hoạt thành công. Vui lòng chuyển sang trang đăng nhập.");
        }

        PendingRegistration previous = otpService.getPendingRegistration(cleanEmail);
        String oldOtp = (previous != null) ? previous.getOtp() : null;
        var oldExpiresAt = (previous != null) ? previous.getExpiresAt() : null;
        var oldLastSentAt = (previous != null) ? previous.getLastSentAt() : null;
        int oldAttempts = (previous != null) ? previous.getAttempts() : 0;

        String newOtp = otpService.resendOtp(cleanEmail);
        PendingRegistration pending = otpService.getPendingRegistration(cleanEmail);
        String fullName = (pending != null) ? pending.getFullName() : "Quý học viên";

        try {
            emailService.sendRegistrationOtpEmail(cleanEmail, fullName, newOtp);
        } catch (RuntimeException ex) {
            if (previous != null) {
                previous.setOtp(oldOtp);
                previous.setExpiresAt(oldExpiresAt);
                previous.setLastSentAt(oldLastSentAt);
                previous.setAttempts(oldAttempts);
            }
            throw ex;
        }

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Mã xác thực OTP mới đã được gửi lại vào email của bạn.",
                "email", cleanEmail,
                "expiresInSeconds", 300
        ));
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request,
                                               HttpServletResponse response) {
        LoginResponse loginResponse = authService.login(request, response);
        return ResponseEntity.ok(loginResponse);
    }

    @GetMapping("/oauth2/pending")
    public ResponseEntity<GoogleOAuthPendingInfoResponse> getPendingGoogleOAuth(
            @RequestParam(value = "token", required = false) String pendingToken) {
        return ResponseEntity.ok(authService.getPendingGoogleRegistration(pendingToken));
    }

    @PostMapping("/oauth2/complete")
    public ResponseEntity<LoginResponse> completeGoogleOAuth(
            @Valid @RequestBody CompleteGoogleOAuthRequest request,
            HttpServletResponse response) {
        LoginResponse loginResponse = authService.completeGoogleRegistration(
                request.getPendingToken(),
                request.getRole()
        );
        if (response != null && loginResponse.getToken() != null) {
            Cookie cookie = new Cookie("access_token", loginResponse.getToken());
            cookie.setPath("/");
            cookie.setHttpOnly(true);
            cookie.setMaxAge(86400);
            response.addCookie(cookie);
        }
        return ResponseEntity.ok(loginResponse);
    }

    /**
     * Tiếp nhận yêu cầu Quên mật khẩu, cấp mật khẩu ngẫu nhiên mới và gửi về email người dùng.
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, Object>> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        String cleanEmail = request.getEmail().trim().toLowerCase();
        authService.resetPasswordAndSendEmail(cleanEmail);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Nếu địa chỉ email tồn tại và đủ điều kiện khôi phục, mật khẩu mới đã được gửi tới hộp thư của bạn.",
                "email", cleanEmail
        ));
    }

    /**
     * Xác minh mật khẩu tạm được cấp qua email và đổi sang mật khẩu mới do người dùng đặt.
     */
    @PostMapping("/reset-password")
    public ResponseEntity<Map<String, Object>> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        String cleanEmail = request.getEmail().trim().toLowerCase();
        authService.resetPasswordWithTemporary(request);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Đổi mật khẩu thành công! Bạn có thể đăng nhập bằng mật khẩu mới.",
                "email", cleanEmail
        ));
    }

    @PostMapping("/change-password-first-time")
    public ResponseEntity<Map<String, Object>> changePasswordFirstTime(
            @Valid @RequestBody FirstTimePasswordChangeRequest request,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {

        String token = (authHeader != null && authHeader.startsWith("Bearer "))
                ? authHeader.substring(7)
                : null;

        if (token == null || !jwtTokenProvider.validateToken(token)) {
            throw new BadRequestException("Phiên làm việc không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.");
        }

        String email = jwtTokenProvider.getEmailFromToken(token);
        Map<String, Object> result = authService.changePasswordFirstTime(request, email);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/me")
    public ResponseEntity<UserSummaryDto> getCurrentUser(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @CookieValue(value = "access_token", required = false) String cookieToken) {
        String token = (authHeader != null && authHeader.startsWith("Bearer "))
                ? authHeader.substring(7)
                : cookieToken;

        if (token == null || !jwtTokenProvider.validateToken(token)) {
            throw new BadRequestException("Phiên làm việc không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.");
        }

        String email = jwtTokenProvider.getEmailFromToken(token);
        UserSummaryDto userSummary = authService.getCurrentUser(email);
        return ResponseEntity.ok(userSummary);
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpServletResponse response) {
        authService.logout(response);
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Đăng xuất thành công",
                "redirectUrl", "/login"
        ));
    }
}
