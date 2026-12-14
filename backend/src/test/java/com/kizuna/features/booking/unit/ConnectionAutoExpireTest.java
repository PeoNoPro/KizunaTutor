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
 * Unit test FE-08 / BR-02 tự hết hạn yêu cầu kết nối - ConnectionRequestServiceImpl.expireStaleDirectRequests() (gọi từ BookingExpiryScheduler).
 */
class ConnectionAutoExpireTest extends ConnectionUnitTestBase {

    @Test @DisplayName("UTCID01: Tác vụ nền: yêu cầu chờ quá 24 giờ -> Expired, báo cả hai bên (BR-02)")
    void utcid01_autoExpire() {
        ConnectionRequest cr = request(ConnectionRequestStatus.PENDING, 25, 2, "18:00");
        when(requests.findByRequestTypeAndStatusAndCreatedAtBefore(eq(ConnectionRequestType.DIRECT), eq(ConnectionRequestStatus.PENDING), any()))
                .thenReturn(List.of(cr));

        assertEquals(1, service.expireStaleDirectRequests());

        assertEquals(ConnectionRequestStatus.EXPIRED, cr.getStatus());
        assertEquals("Tự động hết hạn vì gia sư chưa phản hồi trong 24 giờ", cr.getResponseMessage());
        verify(events).publish(endsWith(":expired:learner"), any(), any(), any(), any(), eq(List.of(learnerUser.getUserId())));
        verify(events).publish(endsWith(":expired:tutor"), any(), any(), any(), any(), eq(List.of(tutorUser.getUserId())));
    }

    @Test @DisplayName("UTCID02: Đề nghị đổi giờ quá 24 giờ mà học viên chưa chọn giờ khác -> Expired, báo gia sư")
    void utcid02_rescheduleNoNewTime() {
        ConnectionRequest cr = request(ConnectionRequestStatus.RESCHEDULE_REQUESTED, 30, 2, "18:00");
        when(requests.findByRequestTypeAndStatusAndRespondedAtBefore(eq(ConnectionRequestType.DIRECT),
                eq(ConnectionRequestStatus.RESCHEDULE_REQUESTED), any())).thenReturn(List.of(cr));

        service.expireStaleDirectRequests();

        assertEquals(ConnectionRequestStatus.EXPIRED, cr.getStatus());
        verify(events).publish(endsWith(":reschedule-expired"), any(), any(), any(), any(), eq(List.of(tutorUser.getUserId())));
    }

    @Test @DisplayName("UTCID03: Đồng ý quá đúng 24 giờ mà chưa tạo lớp -> Expired, báo cả hai bên")
    void utcid03_acceptedWithoutClass() {
        // Hạn tạo lớp tính đúng 24 giờ trước thời điểm chạy tác vụ
        {
            org.mockito.ArgumentCaptor<java.time.OffsetDateTime> before = org.mockito.ArgumentCaptor.forClass(java.time.OffsetDateTime.class);
            java.time.OffsetDateTime start = java.time.OffsetDateTime.now();

            service.expireStaleDirectRequests();

            verify(requests).findAcceptedDirectWithoutClassBefore(before.capture());
            long hours = java.time.Duration.between(before.getValue(), start).toMinutes();
            assertTrue(Math.abs(hours - 24 * 60) <= 1, "mốc = bây giờ - 24 giờ");
        }
        // Gia sư đồng ý quá 24 giờ mà chưa tạo lớp -> tự hủy (Expired), trả ca, báo cả hai bên
        {
            ConnectionRequest cr = request(ConnectionRequestStatus.ACCEPTED, 30, 2, "18:00");
            when(requests.findAcceptedDirectWithoutClassBefore(any())).thenReturn(List.of(cr));

            service.expireStaleDirectRequests();

            assertEquals(ConnectionRequestStatus.EXPIRED, cr.getStatus());
            assertEquals("Tự hủy vì gia sư không tạo lớp học trong 24 giờ sau khi đồng ý kết nối", cr.getResponseMessage());
            verify(requests).save(cr);
            verify(events).publish(endsWith(":no-class:learner"), any(), any(), any(), any(), eq(List.of(learnerUser.getUserId())));
            verify(events).publish(endsWith(":no-class:tutor"), any(), any(), any(), any(), eq(List.of(tutorUser.getUserId())));
        }
    }
}
