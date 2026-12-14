package com.kizuna.features.admin.service;

import com.kizuna.core.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/** Nhân viên không phải Admin (Quản lý, CS, Cán bộ học vụ) đổi được mật khẩu của chính mình. */
class OperationsAccessPolicyProfileTest {

    private final OperationsActorResolver actors = mock(OperationsActorResolver.class);
    private final OperationsAccessPolicy policy = new OperationsAccessPolicy(actors);

    private boolean call(String method, String path) throws Exception {
        return policy.preHandle(new MockHttpServletRequest(method, path), new MockHttpServletResponse(), new Object());
    }

    @Test
    @DisplayName("Lấy mã CSRF và đổi mật khẩu chỉ cần là nhân viên, không cần Admin")
    void staffCanReachPasswordChange() throws Exception {
        assertTrue(call("GET", "/api/admin/operations/profile/csrf"));
        assertTrue(call("PUT", "/api/admin/operations/profile/password"));
        verify(actors, times(2)).requireStaff();
        verify(actors, never()).requireAdmin();
    }

    @Test
    @DisplayName("Đổi mật khẩu không bị chặn bởi yêu cầu đổi mật khẩu lần đầu")
    void pendingPasswordChangeDoesNotBlockPasswordChange() throws Exception {
        doThrow(new BusinessException(403, "Vui lòng đổi mật khẩu lần đầu")).when(actors).rejectPendingPasswordChange();
        assertTrue(call("PUT", "/api/admin/operations/profile/password"));
        assertTrue(call("GET", "/api/admin/operations/profile/csrf"));
        assertThrows(BusinessException.class, () -> call("PUT", "/api/admin/operations/profile"));
    }

    @Test
    @DisplayName("Các chức năng quản trị khác vẫn chỉ dành cho Admin")
    void otherOperationsStillRequireAdmin() throws Exception {
        call("GET", "/api/admin/operations/staff");
        call("GET", "/api/admin/operations/csrf");
        verify(actors, times(2)).requireAdmin();
        verify(actors, never()).requireStaff();
    }
}
