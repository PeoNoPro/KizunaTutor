package com.kizuna.features.booking.unit;

import com.kizuna.core.entity.Role;
import com.kizuna.core.entity.User;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.features.booking.entity.ConnectionRequest;
import com.kizuna.features.booking.entity.ConnectionRequestStatus;
import com.kizuna.features.booking.entity.ConnectionRequestType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-08 / UC-08.06 Cancel Connection Request - ConnectionRequestServiceImpl.cancel(email, requestId).
 */
class ConnectionCancelTest extends ConnectionUnitTestBase {

    @Test @DisplayName("UTCID01: Học viên hủy yêu cầu đang chờ -> Cancelled, báo gia sư")
    void utcid01_cancel() {
        asLearner();
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 1, 2, "18:00");

        service.cancel(LEARNER_EMAIL, REQUEST_ID);

        assertEquals(ConnectionRequestStatus.CANCELLED, cr.getStatus());
        verify(events).publish(contains(":cancelled"), eq("CONNECTION"), any(), any(), any(), eq(List.of(tutorUser.getUserId())));
    }

    @Test @DisplayName("UTCID02: Yêu cầu không còn Pending -> 400; học viên khác hủy -> 403; không đổi trạng thái")
    void utcid02_cannotCancel() {
        // Yêu cầu không còn Pending -> 400 'Chỉ có thể hủy yêu cầu kết nối đang chờ gia sư phản hồi'
        {
            asLearner();
            ConnectionRequest cr = request(ConnectionRequestStatus.ACCEPTED, 1, 2, "18:00");
            var ex = assertThrows(BadRequestException.class, () -> service.cancel(LEARNER_EMAIL, REQUEST_ID));
            assertEquals("Chỉ có thể hủy yêu cầu kết nối đang chờ gia sư phản hồi", ex.getMessage());
            assertEquals(ConnectionRequestStatus.ACCEPTED, cr.getStatus());
        }
        // Học viên khác hủy yêu cầu -> 403
        {
            User other = User.builder().userId(UUID.randomUUID()).email("b@test.com").role(Role.builder().roleName("ROLE_LEARNER").build()).build();
            when(users.findByEmail("b@test.com")).thenReturn(Optional.of(other));
            ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 1, 2, "18:00");

            var ex = assertThrows(AccessDeniedException.class, () -> service.cancel("b@test.com", REQUEST_ID));
            assertEquals("Bạn không có quyền hủy yêu cầu kết nối này", ex.getMessage());
            assertEquals(ConnectionRequestStatus.PENDING, cr.getStatus());
        }
    }

    @Test @DisplayName("UTCID03: Gia sư đề nghị đổi giờ, học viên chọn 'Không đổi giờ' -> Cancelled, giữ lý do của gia sư, báo gia sư")
    void utcid03_declineReschedule() {
        asLearner();
        ConnectionRequest cr = request(ConnectionRequestStatus.RESCHEDULE_REQUESTED, 3, 2, "18:00");
        cr.setResponseMessage("Tối thứ hai thầy bận");

        service.cancel(LEARNER_EMAIL, REQUEST_ID);

        assertEquals(ConnectionRequestStatus.CANCELLED, cr.getStatus());
        assertEquals("Tối thứ hai thầy bận", cr.getResponseMessage());
        verify(events).publish(contains(":reschedule-declined"), eq("CONNECTION"), any(), any(), any(), eq(List.of(tutorUser.getUserId())));
    }
}
