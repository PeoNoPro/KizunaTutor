package com.kizuna.features.auth.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;

/**
 * Fallback xử lý /oauth2/authorization/google khi Google Client ID chưa được cấu hình hợp lệ
 * (Spring Security OAuth2AuthorizationRequestResolver trả null và chuyển yêu cầu tới đây).
 */
@Slf4j
@Controller
public class GoogleOAuthController {

    public static final String PLACEHOLDER_CLIENT_ID = "1029384756-kizunatutor-google-client.apps.googleusercontent.com";

    @GetMapping("/oauth2/authorization/google")
    public void authorizeGoogle(HttpServletResponse response) throws IOException {
        log.warn("[OAUTH2] Chưa cấu hình Google Client ID thật; từ chối chuyển hướng đăng nhập Google.");
        response.sendRedirect("/login?error=oauth2_not_configured");
    }
}
