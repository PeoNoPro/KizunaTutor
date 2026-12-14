package com.kizuna.features.auth.security;

import com.kizuna.core.entity.RoleEnum;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.auth.dto.response.LoginResponse;
import com.kizuna.features.auth.service.AuthService;
import com.kizuna.features.auth.service.GoogleOAuthPendingStore;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Xử lý callback sau khi Google OAuth2 xác thực thành công:
 * - Nếu Gmail đã có tài khoản: cấp JWT + cookie access_token và chuyển hướng tương đối về /login?token=...
 * - Nếu Gmail mới chưa có tài khoản: lưu phiên chờ chọn vai trò (Học viên / Gia sư) và chuyển về /login?oauthPending=...
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GoogleOAuth2SuccessHandler implements AuthenticationSuccessHandler {

    private final AuthService authService;
    private final GoogleOAuthPendingStore pendingStore;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) {
        String suggestedRole = consumeSuggestedRole(request);
        clearOAuth2SessionContext(request);

        Object principal = authentication != null ? authentication.getPrincipal() : null;
        if (!(principal instanceof OAuth2User oauth2User)) {
            expireAccessTokenCookie(response);
            redirectRelative(response, "/login?error=oauth2_process_error");
            return;
        }

        String email = oauth2User.getAttribute("email");
        Object emailVerifiedAttr = oauth2User.getAttribute("email_verified");
        boolean emailUnverified = Boolean.FALSE.equals(emailVerifiedAttr)
                || "false".equalsIgnoreCase(String.valueOf(emailVerifiedAttr));
        if (email == null || email.isBlank() || (emailVerifiedAttr != null && emailUnverified)) {
            expireAccessTokenCookie(response);
            redirectRelative(response, "/login?error=email_not_provided");
            return;
        }

        String fullName = oauth2User.getAttribute("name");
        String picture = oauth2User.getAttribute("picture");

        try {
            Optional<LoginResponse> existingLogin = authService.authenticateExistingGoogleUser(email, picture);
            if (existingLogin.isEmpty()) {
                String pendingToken = pendingStore.create(email, fullName, picture, suggestedRole);
                expireAccessTokenCookie(response);
                String pendingRedirect = UriComponentsBuilder.fromUriString("/login")
                        .queryParam("oauthPending", pendingToken)
                        .encode(StandardCharsets.UTF_8)
                        .build().toUriString();
                redirectRelative(response, pendingRedirect);
                return;
            }

            LoginResponse loginResponse = existingLogin.get();
            String token = loginResponse.getToken();

            Cookie cookie = new Cookie("access_token", token);
            cookie.setPath("/");
            cookie.setHttpOnly(true);
            cookie.setMaxAge(86400);
            response.addCookie(cookie);

            String role = loginResponse.getUser() != null ? loginResponse.getUser().getRole() : RoleEnum.ROLE_LEARNER.name();
            String resolvedName = loginResponse.getUser() != null ? loginResponse.getUser().getFullName() : "Học Viên Kizuna";
            String resolvedEmail = loginResponse.getUser() != null ? loginResponse.getUser().getEmail() : email.trim().toLowerCase();

            String redirectUrl = UriComponentsBuilder.fromUriString("/login")
                    .queryParam("token", token)
                    .queryParam("role", role)
                    .queryParam("email", resolvedEmail)
                    .queryParam("name", resolvedName)
                    .encode(StandardCharsets.UTF_8)
                    .build().toUriString();

            redirectRelative(response, redirectUrl);
        } catch (BusinessException ex) {
            log.warn("[OAUTH2] Từ chối đăng nhập Google cho {}: {}", email, ex.getMessage());
            expireAccessTokenCookie(response);
            redirectRelative(response, "/login?error=account_blocked");
        } catch (Exception ex) {
            log.error("[OAUTH2] Lỗi xử lý đăng nhập Google cho {}: {}", email, ex.getMessage(), ex);
            expireAccessTokenCookie(response);
            redirectRelative(response, "/login?error=oauth2_process_error");
        }
    }

    private void clearOAuth2SessionContext(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        if (request == null) {
            return;
        }
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(GoogleOAuth2AuthorizationRequestResolver.SESSION_SELECTED_ROLE);
            session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
            try {
                session.invalidate();
            } catch (IllegalStateException ignored) {
                // Session đã bị hủy trước đó
            }
        }
    }

    private void expireAccessTokenCookie(HttpServletResponse response) {
        if (response == null) {
            return;
        }
        Cookie expired = new Cookie("access_token", "");
        expired.setPath("/");
        expired.setHttpOnly(true);
        expired.setMaxAge(0);
        response.addCookie(expired);
    }

    private String consumeSuggestedRole(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object raw = session.getAttribute(GoogleOAuth2AuthorizationRequestResolver.SESSION_SELECTED_ROLE);
        session.removeAttribute(GoogleOAuth2AuthorizationRequestResolver.SESSION_SELECTED_ROLE);
        if (RoleEnum.ROLE_TUTOR.name().equals(raw)) {
            return RoleEnum.ROLE_TUTOR.name();
        }
        if (RoleEnum.ROLE_LEARNER.name().equals(raw)) {
            return RoleEnum.ROLE_LEARNER.name();
        }
        return null;
    }

    private void redirectRelative(HttpServletResponse response, String location) {
        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader("Location", location);
    }
}
