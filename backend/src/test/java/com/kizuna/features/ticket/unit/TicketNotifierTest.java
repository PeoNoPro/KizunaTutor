package com.kizuna.features.ticket.unit;

import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.ticket.service.SupportTicketNotifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10 (gửi sang FE-12): Thông báo tự động cho yêu cầu hỗ trợ - SupportTicketNotifier. (UC-120 mục "Support ticket")
 * Nhân viên trả lời / giải quyết / nhận xử lý → người gửi; người gửi trả lời → nhân viên phụ trách; yêu cầu mới → mọi CS;
 * chuyển cấp hoặc đổi người nhận → Quản lý mới; trả kết quả → nhân viên. Đường dẫn mở đúng trang theo vai trò người nhận.
 */
class TicketNotifierTest {
    private static final UUID TICKET = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID REQUESTER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID CS = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID MANAGER = UUID.fromString("00000000-0000-0000-0000-000000000004");
    private static final UUID OLD_MANAGER = UUID.fromString("00000000-0000-0000-0000-000000000005");

    private final NotificationEvents events = mock(NotificationEvents.class);
    private final SupportTicketNotifier notifier = new SupportTicketNotifier(events);

    private static Map<String, Object> ticket(String requesterRole, UUID assignee) {
        var t = new HashMap<String, Object>();
        t.put("ticket_id", TICKET); t.put("subject", "Không vào được lớp"); t.put("user_id", REQUESTER); t.put("requester_role", requesterRole);
        t.put("assigned_to", assignee); t.put("escalated_to", MANAGER); t.put("version", 4L);
        return t;
    }

    private void sentTo(UUID recipient, String path, String title) {
        verify(events).publish(anyString(), eq("TICKET"), eq(title), anyString(), eq(path), eq(List.of(recipient)));
    }

    private void nothingSent() { verifyNoInteractions(events); }

    @Test @DisplayName("UTCID01: Nhân viên trả lời yêu cầu của học viên -> báo học viên, mở /learner/support/tickets/{id}, mã sự kiện gắn phiên bản mới")
    void utcid01_staffReplyToLearner() {
        notifier.message(ticket("ROLE_LEARNER", CS), false);
        verify(events).publish(eq("ticket:" + TICKET + ":v5:message:" + REQUESTER), eq("TICKET"), eq("Có phản hồi mới cho yêu cầu hỗ trợ"),
                anyString(), eq("/learner/support/tickets/" + TICKET), eq(List.of(REQUESTER)));
    }

    @Test @DisplayName("UTCID02: Người gửi bổ sung thông tin -> báo nhân viên đang phụ trách, mở /cs/support/tickets/{id}")
    void utcid02_requesterReplyToStaff() {
        notifier.message(ticket("ROLE_LEARNER", CS), true);
        sentTo(CS, "/cs/support/tickets/" + TICKET, "Người dùng bổ sung thông tin");
    }

    @Test @DisplayName("UTCID03: Người gửi bổ sung khi chưa có nhân viên phụ trách -> không gửi cho ai")
    void utcid03_requesterReplyWithoutAssignee() {
        notifier.message(ticket("ROLE_LEARNER", null), true);
        nothingSent();
    }

    @Test @DisplayName("UTCID04: Nhân viên nhận xử lý -> báo người gửi 'Yêu cầu hỗ trợ đã được tiếp nhận'")
    void utcid04_claimed() {
        notifier.claimed(ticket("ROLE_LEARNER", CS));
        sentTo(REQUESTER, "/learner/support/tickets/" + TICKET, "Yêu cầu hỗ trợ đã được tiếp nhận");
    }

    @Test @DisplayName("UTCID05: Nhân viên giải quyết -> báo người gửi 'Yêu cầu hỗ trợ đã được giải quyết'")
    void utcid05_resolved() {
        notifier.command(ticket("ROLE_TUTOR", CS), "resolve", null);
        sentTo(REQUESTER, "/tutor/support/tickets/" + TICKET, "Yêu cầu hỗ trợ đã được giải quyết");
    }

    @Test @DisplayName("UTCID06: Chuyển cấp -> báo Quản lý nhận, mở /manager/support/tickets/{id}")
    void utcid06_escalated() {
        notifier.command(ticket("ROLE_LEARNER", CS), "escalate", null);
        sentTo(MANAGER, "/manager/support/tickets/" + TICKET, "Có yêu cầu hỗ trợ được chuyển lên");
    }

    @Test @DisplayName("UTCID07: Đổi người nhận sang Quản lý khác -> báo Quản lý mới")
    void utcid07_recipientChanged() {
        notifier.command(ticket("ROLE_LEARNER", CS), "recipient", OLD_MANAGER);
        sentTo(MANAGER, "/manager/support/tickets/" + TICKET, "Có yêu cầu hỗ trợ được chuyển lên");
    }

    @Test @DisplayName("UTCID08: 'Đổi' người nhận nhưng vẫn là Quản lý cũ -> không gửi lại")
    void utcid08_recipientUnchanged() {
        notifier.command(ticket("ROLE_LEARNER", CS), "recipient", MANAGER);
        nothingSent();
    }

    @Test @DisplayName("UTCID09: Quản lý trả kết quả -> báo nhân viên phụ trách 'Quản lý đã trả kết quả'")
    void utcid09_returned() {
        notifier.command(ticket("ROLE_LEARNER", CS), "return", MANAGER);
        sentTo(CS, "/cs/support/tickets/" + TICKET, "Quản lý đã trả kết quả");
    }

    @Test @DisplayName("UTCID10: Yêu cầu mới -> báo mọi nhân viên hỗ trợ đang hoạt động")
    void utcid10_created() {
        notifier.created(ticket("ROLE_LEARNER", null));
        verify(events).publishToRole(eq("ticket:" + TICKET + ":created"), eq("TICKET"), eq("Có yêu cầu hỗ trợ mới"), anyString(),
                eq("/cs/support/tickets/" + TICKET), eq("ROLE_CS_STAFF"));
    }

}
