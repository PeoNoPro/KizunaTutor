package com.kizuna.core.security;

import com.kizuna.core.entity.Role;
import com.kizuna.core.entity.User;
import com.kizuna.core.entity.UserAccountStatus;
import com.kizuna.core.repository.UserRepository;
import com.kizuna.features.admin.service.OperationsActorResolver;
import com.kizuna.features.notification.controller.NotificationController;
import com.kizuna.features.notification.service.NotificationInboxService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thông báo / Hỗ trợ / Quản trị vận hành / Chính sách đi chung chuỗi bảo mật với cả hệ thống:
 * đọc token ở header, tài khoản bị khóa nhận 401 ACCOUNT_BLOCKED, thao tác ghi vẫn cần mã CSRF.
 */
@WebMvcTest(NotificationController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, RestAuthErrorHandlers.class})
class OperationsSharedChainSecurityTest {

    @Autowired private MockMvc mockMvc;
    @MockBean private NotificationInboxService service;
    @MockBean private JwtTokenProvider jwtTokenProvider;
    @MockBean private JwtTokenVerifier jwtTokenVerifier;
    @MockBean private UserRepository userRepository;
    @MockBean private OperationsActorResolver operationsActorResolver;

    private void givenUser(String token, UserAccountStatus status) {
        User user = User.builder().userId(UUID.randomUUID()).email("user@kizuna.vn").fullName("Người dùng")
                .role(Role.builder().roleId((short) 6).roleName("ROLE_LEARNER").build())
                .accountStatus(status).build();
        when(jwtTokenProvider.validateToken(token)).thenReturn(true);
        when(jwtTokenProvider.getEmailFromToken(token)).thenReturn("user@kizuna.vn");
        when(userRepository.findByEmail("user@kizuna.vn")).thenReturn(Optional.of(user));
    }

    @Test
    @DisplayName("Tài khoản bị khóa giữa chừng: API thông báo trả 401 ACCOUNT_BLOCKED, không gọi tới service")
    void blockedAccountGets401AccountBlocked() throws Exception {
        givenUser("tok-blocked", UserAccountStatus.SUSPENDED);
        mockMvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", "Bearer tok-blocked"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_BLOCKED"))
                .andExpect(jsonPath("$.message").value(JwtAuthenticationFilter.BLOCKED_ACCOUNT_MESSAGE));
        verify(service, never()).unreadCount();
    }

    @Test
    @DisplayName("Chưa đăng nhập: 401, không cho vào route thông báo")
    void anonymousGets401() throws Exception {
        mockMvc.perform(get("/api/v1/notifications/unread-count")).andExpect(status().isUnauthorized());
        verify(service, never()).unreadCount();
    }

    @Test
    @DisplayName("Tài khoản đang hoạt động đọc được bằng token ở header")
    void activeAccountReadsWithBearerToken() throws Exception {
        givenUser("tok-active", UserAccountStatus.ACTIVE);
        when(service.unreadCount()).thenReturn(Map.of("unreadCount", 3));
        mockMvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", "Bearer tok-active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(3));
    }

    @Test
    @DisplayName("Thao tác ghi trên route thông báo vẫn cần mã CSRF")
    void writesStillRequireCsrf() throws Exception {
        givenUser("tok-active", UserAccountStatus.ACTIVE);
        UUID id = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/notifications/" + id + "/read").header("Authorization", "Bearer tok-active"))
                .andExpect(status().isForbidden());
        verify(service, never()).markRead(any());
        mockMvc.perform(post("/api/v1/notifications/" + id + "/read").header("Authorization", "Bearer tok-active").with(csrf()))
                .andExpect(status().isOk());
    }
}
