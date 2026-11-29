package com.kizuna.core.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Token đăng nhập hợp lệ phải thắng phiên cũ còn lưu trong session (ví dụ phiên Google có tên là mã "sub"),
 * nếu không API thông báo nhận nhầm tài khoản và báo 403.
 */
class JwtAuthenticationAdapterTest {
    private final JwtTokenVerifier verifier = mock(JwtTokenVerifier.class);
    private final JwtAuthenticationAdapter adapter = new JwtAuthenticationAdapter(verifier);

    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    private Authentication run(MockHttpServletRequest request) throws Exception {
        var seen = new AtomicReference<Authentication>();
        adapter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain() {
            @Override public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                seen.set(SecurityContextHolder.getContext().getAuthentication());
            }
        });
        return seen.get();
    }

    private static MockHttpServletRequest notifications(String bearer) {
        var request = new MockHttpServletRequest("GET", "/api/v1/notifications/me");
        if (bearer != null) request.addHeader("Authorization", "Bearer " + bearer);
        return request;
    }

    @Test @DisplayName("Phiên Google cũ trong session + token hợp lệ -> dùng tài khoản của token, không sửa phiên đã lưu")
    void validTokenOverridesSessionLogin() throws Exception {
        var sessionContext = SecurityContextHolder.createEmptyContext();
        var googleSession = new UsernamePasswordAuthenticationToken("108234567890123456789", null, List.of());
        sessionContext.setAuthentication(googleSession);
        SecurityContextHolder.setContext(sessionContext);
        when(verifier.verify("good")).thenReturn(new UsernamePasswordAuthenticationToken("learner@test.invalid", null, List.of()));

        var used = run(notifications("good"));

        assertEquals("learner@test.invalid", used.getName());
        assertSame(googleSession, sessionContext.getAuthentication(), "phiên trong session giữ nguyên");
    }

    @Test @DisplayName("Không có token -> giữ phiên đang có")
    void noTokenKeepsExistingLogin() throws Exception {
        var existing = new UsernamePasswordAuthenticationToken("someone@test.invalid", null, List.of());
        SecurityContextHolder.getContext().setAuthentication(existing);

        assertSame(existing, run(notifications(null)));
    }

    @Test @DisplayName("Token sai và chưa đăng nhập -> vẫn chưa đăng nhập")
    void invalidTokenStaysAnonymous() throws Exception {
        when(verifier.verify("bad")).thenReturn(null);

        assertNull(run(notifications("bad")));
    }
}
