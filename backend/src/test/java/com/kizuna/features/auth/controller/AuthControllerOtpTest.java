package com.kizuna.features.auth.controller;

import com.kizuna.core.exception.GlobalExceptionHandler;
import com.kizuna.core.exception.ServiceUnavailableException;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.core.security.JwtTokenProvider;
import com.kizuna.features.auth.dto.request.ResendOtpRequest;
import com.kizuna.features.auth.dto.response.PendingRegistration;
import com.kizuna.features.auth.service.AuthService;
import com.kizuna.features.auth.service.EmailService;
import com.kizuna.features.auth.service.impl.OtpServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerOtpTest {

    @Test
    void resendOtpRestoresPreviousOtpAndCooldownAndReturns503WhenEmailFails() throws Exception {
        AuthService authService = mock(AuthService.class);
        OtpServiceImpl otpService = new OtpServiceImpl();
        EmailService emailService = mock(EmailService.class);
        UserRepository userRepository = mock(UserRepository.class);
        JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);

        when(userRepository.findByEmail("learner@test.com")).thenReturn(Optional.empty());
        String initialOtp = otpService.generateAndSaveOtp(
                "learner@test.com", "Nguyen Van A", "hash", "ROLE_LEARNER", "N3"
        );
        PendingRegistration pending = otpService.getPendingRegistration("learner@test.com");
        Instant previousSentAt = Instant.now().minusSeconds(70);
        Instant previousExpiresAt = pending.getExpiresAt();
        pending.setLastSentAt(previousSentAt);

        doThrow(new ServiceUnavailableException("Không thể gửi email xác thực OTP lúc này."))
                .when(emailService).sendRegistrationOtpEmail(anyString(), anyString(), anyString());

        AuthController controller = new AuthController(
                authService, otpService, emailService, userRepository, jwtTokenProvider
        );
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mockMvc.perform(post("/api/auth/register/resend-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"learner@test.com\"}"))
                .andExpect(status().isServiceUnavailable());

        assertEquals(initialOtp, pending.getOtp());
        assertEquals(previousSentAt, pending.getLastSentAt());
        assertEquals(previousExpiresAt, pending.getExpiresAt());
    }
}
