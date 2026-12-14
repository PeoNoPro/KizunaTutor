package com.kizuna.core.exception;

import com.kizuna.core.security.JwtAuthenticationFilter;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GlobalExceptionHandlerBlockedAccountTest {

    @Test
    void forbidden_whenBlockedAccountAttributeSet_returns401WithAccountBlockedCode() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(JwtAuthenticationFilter.BLOCKED_ACCOUNT_ATTRIBUTE, Boolean.TRUE);

        ResponseEntity<?> res = handler.forbidden(new AccessDeniedException("Denied"), request);

        assertEquals(401, res.getStatusCode().value());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) res.getBody();
        assertEquals("ACCOUNT_BLOCKED", body.get("code"));
        assertEquals(JwtAuthenticationFilter.BLOCKED_ACCOUNT_MESSAGE, body.get("message"));
    }
}
