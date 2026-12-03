package com.kizuna.features.auth.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.mockito.Mockito.*;

@DisplayName("Google OAuth Fallback Controller Unit Tests")
class GoogleOAuthControllerTest {

    private GoogleOAuthController controller;
    private HttpServletResponse response;

    @BeforeEach
    void setUp() {
        controller = new GoogleOAuthController();
        response = mock(HttpServletResponse.class);
    }

    @Test
    @DisplayName("Khi Google OAuth2 chưa được cấu hình và rơi về fallback controller -> Chuyển hướng /login?error=oauth2_not_configured")
    void authorizeGoogle_fallback_shouldRedirectToLoginWithError() throws IOException {
        controller.authorizeGoogle(response);

        verify(response, times(1)).sendRedirect("/login?error=oauth2_not_configured");
    }
}
