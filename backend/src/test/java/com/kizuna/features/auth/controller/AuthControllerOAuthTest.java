package com.kizuna.features.auth.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.GlobalExceptionHandler;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.core.security.JwtTokenProvider;
import com.kizuna.features.auth.dto.request.CompleteGoogleOAuthRequest;
import com.kizuna.features.auth.dto.response.GoogleOAuthPendingInfoResponse;
import com.kizuna.features.auth.dto.response.LoginResponse;
import com.kizuna.features.auth.dto.response.UserSummaryDto;
import com.kizuna.features.auth.service.AuthService;
import com.kizuna.features.auth.service.EmailService;
import com.kizuna.features.auth.service.OtpService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("AuthController Google OAuth Pending/Complete Endpoint Tests")
class AuthControllerOAuthTest {

    private AuthService authService;
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        AuthController controller = new AuthController(
                authService,
                mock(OtpService.class),
                mock(EmailService.class),
                mock(UserRepository.class),
                mock(JwtTokenProvider.class)
        );
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/auth/oauth2/pending?token=... trả về valid=true và suggestedRole")
    void getPendingOAuth_returns200WithSuggestedRole() throws Exception {
        when(authService.getPendingGoogleRegistration("tok-123"))
                .thenReturn(GoogleOAuthPendingInfoResponse.builder()
                        .valid(true)
                        .suggestedRole("ROLE_TUTOR")
                        .build());

        mockMvc.perform(get("/api/auth/oauth2/pending").param("token", "tok-123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.suggestedRole").value("ROLE_TUTOR"));
    }

    @Test
    @DisplayName("POST /api/auth/oauth2/complete trả về LoginResponse và đặt cookie HttpOnly access_token")
    void completeOAuth_setsHttpOnlyAccessTokenCookieAndReturnsLoginResponse() throws Exception {
        LoginResponse loginResponse = LoginResponse.builder()
                .token("jwt-new-tutor")
                .redirectUrl("/tutor/dashboard")
                .user(UserSummaryDto.builder()
                        .email("tutor@gmail.com")
                        .fullName("Gia Sư")
                        .role("ROLE_TUTOR")
                        .build())
                .build();
        when(authService.completeGoogleRegistration("tok-123", "ROLE_TUTOR")).thenReturn(loginResponse);

        CompleteGoogleOAuthRequest payload = CompleteGoogleOAuthRequest.builder()
                .pendingToken("tok-123")
                .role("ROLE_TUTOR")
                .build();

        mockMvc.perform(post("/api/auth/oauth2/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("jwt-new-tutor"))
                .andExpect(jsonPath("$.user.role").value("ROLE_TUTOR"))
                .andExpect(jsonPath("$.redirectUrl").value("/tutor/dashboard"))
                .andExpect(cookie().value("access_token", "jwt-new-tutor"))
                .andExpect(cookie().httpOnly("access_token", true))
                .andExpect(cookie().path("access_token", "/"));
    }

    @Test
    @DisplayName("POST /api/auth/oauth2/complete thiếu role hoặc pendingToken -> trả về 400")
    void completeOAuth_whenMissingFields_returns400() throws Exception {
        mockMvc.perform(post("/api/auth/oauth2/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pendingToken\":\"tok-123\",\"role\":\"\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("GET /api/auth/oauth2/pending token hết hạn/không hợp lệ -> trả về 400")
    void getPendingOAuth_whenInvalidToken_returns400() throws Exception {
        when(authService.getPendingGoogleRegistration("expired"))
                .thenThrow(new BadRequestException("Phiên đăng ký Google đã hết hạn hoặc không hợp lệ."));

        mockMvc.perform(get("/api/auth/oauth2/pending").param("token", "expired"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Phiên đăng ký Google đã hết hạn hoặc không hợp lệ."));
    }

    @Test
    @DisplayName("POST /api/auth/oauth2/complete token hết hạn hoặc role không hợp lệ -> trả 400 và không đặt cookie access_token")
    void completeOAuth_whenServiceThrowsBadRequest_returns400WithoutCookie() throws Exception {
        when(authService.completeGoogleRegistration("expired", "ROLE_ADMIN"))
                .thenThrow(new BadRequestException("Vui lòng chọn vai trò Học viên hoặc Gia sư."));

        mockMvc.perform(post("/api/auth/oauth2/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pendingToken\":\"expired\",\"role\":\"ROLE_ADMIN\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(cookie().doesNotExist("access_token"));
    }
}
