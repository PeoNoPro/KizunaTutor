package com.kizuna.features.ticket.unit;

import com.kizuna.features.ticket.service.SupportTicketSla;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Xem một yêu cầu hỗ trợ - SupportTicketServiceImpl.detail, messages, download, history và SupportTicketSla.
 * Spec 010 FR-012: người gửi không nhận thông tin nội bộ (lý do chuyển cấp, quyết định, hạn phản hồi, lịch sử nội bộ).
 * Nhân viên thấy hạn phản hồi theo mức ưu tiên (Khẩn cấp 1 giờ, Cao 4 giờ, Bình thường 8 giờ, Thấp 24 giờ) và lịch sử yêu cầu của người gửi.
 */
class TicketViewTest extends TicketServiceTestBase {
    private static final UUID MESSAGE_1 = UUID.randomUUID(), MESSAGE_2 = UUID.randomUUID(), FILE = UUID.randomUUID();

    private Map<String, Object> stored(String status, UUID escalatedTo) {
        var t = ticket(status, CS, escalatedTo);
        t.put("category", "ACCOUNT"); t.put("requester_name", "Học viên A"); t.put("requester_role", "ROLE_LEARNER");
        when(messages.description(TICKET)).thenReturn("Tôi nhập đúng mật khẩu nhưng vẫn báo sai.");
        return t;
    }

    private void escalationOnFile() {
        var e = new HashMap<String, Object>();
        e.put("reason", "Cần hoàn tiền lần trừ thứ hai."); e.put("handling_summary", "Đã kiểm tra giao dịch."); e.put("decision_text", "Đồng ý hoàn tiền.");
        e.put("pending", true);
        when(tickets.escalation(TICKET, false)).thenReturn(List.of(e));
    }

    private void conversation() {
        ticket("IN_PROGRESS", CS, null);
        when(messages.list(TICKET, 0, 20)).thenReturn(List.of(
                Map.of("message_id", MESSAGE_1, "sender_id", OWNER, "sender_name", "Học viên A", "sender_role", "ROLE_LEARNER", "message_text", "Em không vào được lớp."),
                Map.of("message_id", MESSAGE_2, "sender_id", CS, "sender_name", "Nhân viên hỗ trợ", "sender_role", "ROLE_CS_STAFF", "message_text", "Bạn gửi ảnh giúp mình.")));
        when(attachments.metadata(eq(TICKET), anyCollection())).thenReturn(List.of(Map.of("message_id", MESSAGE_1, "attachment_id", FILE, "original_name", "loi.png")));
        when(messages.count(TICKET)).thenReturn(2L);
    }

    // ---------- Chi tiết yêu cầu (detail) ----------

    @Test @DisplayName("UTCID01: Học viên xem yêu cầu của mình -> có nội dung và thông tin liên quan; không có thông tin nội bộ")
    void utcid01_learnerView() {
        as(LEARNER_ACTOR);
        stored("ESCALATED", MANAGER);
        escalationOnFile();

        var view = service.detail(TICKET);

        assertEquals("Tôi nhập đúng mật khẩu nhưng vẫn báo sai.", view.get("description"));
        assertTrue(view.containsKey("relatedContext"));
        for (String internal : List.of("escalation", "requester", "requesterRoleLabel", "slaTargetMinutes", "requesterDisplayName"))
            assertFalse(view.containsKey(internal), internal);
    }

    @Test @DisplayName("UTCID02: Nhân viên xem yêu cầu Bình thường đang chờ -> có vai trò người gửi, hạn phản hồi 8 giờ, số yêu cầu và 5 yêu cầu gần nhất của người gửi")
    void utcid02_csView() {
        as(CS_ACTOR);
        stored("IN_PROGRESS", null);
        var since = OffsetDateTime.now().minusHours(1);
        when(tickets.waitingSince(TICKET)).thenReturn(since);
        when(tickets.requesterTicketCount(OWNER)).thenReturn(3L);
        when(tickets.requesterTickets(OWNER, TICKET, 5)).thenReturn(List.of(Map.of("ticket_id", UUID.randomUUID(), "subject", "Đổi email", "status", "CLOSED")));

        var view = service.detail(TICKET);

        assertEquals("Học viên", view.get("requesterRoleLabel"));
        assertEquals(480L, view.get("slaTargetMinutes"));
        assertEquals(since.plusHours(8), view.get("responseDueAt"));
        @SuppressWarnings("unchecked") var requester = (Map<String, Object>) view.get("requester");
        assertEquals(3L, requester.get("ticketCount"));
        @SuppressWarnings("unchecked") var other = ((List<Map<String, Object>>) requester.get("otherTickets")).get(0);
        assertEquals("Đã đóng", other.get("statusLabel"));
    }

    @Test @DisplayName("UTCID03: Nhân viên xem yêu cầu đã chuyển cấp -> thấy lý do chuyển, tóm tắt xử lý và quyết định của Quản lý")
    void utcid03_csSeesEscalation() {
        as(CS_ACTOR);
        stored("ESCALATED", MANAGER);
        escalationOnFile();
        @SuppressWarnings("unchecked") var e = (Map<String, Object>) service.detail(TICKET).get("escalation");
        assertEquals("Cần hoàn tiền lần trừ thứ hai.", e.get("reason"));
        assertEquals("Đồng ý hoàn tiền.", e.get("decisionText"));
    }

    @Test @DisplayName("UTCID04: Quản lý được chuyển cấp xem -> thấy thông tin chuyển cấp, không có khối thông tin người gửi của nhân viên")
    void utcid04_managerView() {
        as(MANAGER_ACTOR);
        stored("ESCALATED", MANAGER);
        escalationOnFile();
        var view = service.detail(TICKET);
        assertTrue(view.containsKey("escalation"));
        assertFalse(view.containsKey("requester"));
    }

    @Test @DisplayName("UTCID05: Học viên khác mở yêu cầu -> 404, không lộ yêu cầu của người khác")
    void utcid05_otherLearner() {
        as(OTHER_LEARNER_ACTOR);
        stored("IN_PROGRESS", null);
        assertEquals(NOT_FOUND, fails(404, () -> service.detail(TICKET)).getMessage());
    }

    // ---------- Hạn phản hồi (SupportTicketSla) ----------

    @Test @DisplayName("UTCID06: Yêu cầu Khẩn cấp bắt đầu chờ lúc 08:00 -> hạn phản hồi 09:00 (1 giờ)")
    void utcid06_urgentDeadline() {
        var since = OffsetDateTime.parse("2026-11-20T08:00:00+07:00");
        assertEquals(Duration.ofHours(1), SupportTicketSla.target("URGENT"));
        assertEquals(since.plusHours(1), SupportTicketSla.dueAt("URGENT", since));
    }

    // ---------- Trao đổi và tệp đính kèm (messages, download) ----------

    @Test @DisplayName("UTCID07: Học viên xem trao đổi -> có vai trò người gửi, đánh dấu tin của mình, tệp đính kèm đúng tin kèm đường dẫn tải")
    void utcid07_learnerReadsConversation() {
        as(LEARNER_ACTOR);
        conversation();

        var items = items(service.messages(TICKET, 0, 20));

        assertEquals("Học viên", items.get(0).get("senderRoleLabel"));
        assertEquals(true, items.get(0).get("fromRequester"));
        assertEquals(false, items.get(1).get("fromRequester"));
        @SuppressWarnings("unchecked") var file = ((List<Map<String, Object>>) items.get(0).get("attachments")).get(0);
        assertEquals("/api/v1/tickets/" + TICKET + "/attachments/" + FILE, file.get("downloadPath"));
    }

    @Test @DisplayName("UTCID08: Học viên khác xem trao đổi -> 404")
    void utcid08_otherLearnerConversation() {
        as(OTHER_LEARNER_ACTOR);
        conversation();
        assertEquals(NOT_FOUND, fails(404, () -> service.messages(TICKET, 0, 20)).getMessage());
    }

    @Test @DisplayName("UTCID09: Chủ yêu cầu tải tệp đính kèm -> trả nội dung tệp")
    void utcid09_download() {
        as(LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        var content = Map.<String, Object>of("original_name", "loi.png", "content_type", "image/png");
        when(attachments.content(TICKET, FILE)).thenReturn(content);
        assertEquals(content, service.download(TICKET, FILE));
    }

    @Test @DisplayName("UTCID10: Tệp không thuộc yêu cầu này -> 404")
    void utcid10_fileNotInTicket() {
        as(LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        when(attachments.content(TICKET, FILE)).thenReturn(null);
        assertEquals(NOT_FOUND, fails(404, () -> service.download(TICKET, FILE)).getMessage());
    }

    // ---------- Lịch sử xử lý (history) ----------

    @Test @DisplayName("UTCID11: Nhân viên xem lịch sử nhận xử lý -> ghi 'Mới tiếp nhận → Đang xử lý' và 'Chưa phân công → tên'; trường không đổi không hiện")
    void utcid11_history() {
        as(CS_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        var e = new HashMap<String, Object>();
        e.put("event_type", "CLAIM"); e.put("previous_status", "OPEN"); e.put("current_status", "IN_PROGRESS");
        e.put("previous_priority", "MEDIUM"); e.put("current_priority", "MEDIUM");
        e.put("previous_assignee", null); e.put("current_assignee", "Nhân viên hỗ trợ");
        when(audit.list(TICKET, 0, 20)).thenReturn(List.of(e));

        @SuppressWarnings("unchecked") var changes = (List<Map<String, String>>) items(service.history(TICKET, 0, 20)).get(0).get("changes");

        assertEquals(List.of(Map.of("label", "Trạng thái", "before", "Mới tiếp nhận", "after", "Đang xử lý"),
                Map.of("label", "Người phụ trách", "before", "Chưa phân công", "after", "Nhân viên hỗ trợ")), changes);
    }

    @Test @DisplayName("UTCID12: Học viên xem lịch sử nội bộ -> 403 'Lịch sử nội bộ chỉ dành cho bộ phận xử lý.'")
    void utcid12_learnerHistoryDenied() {
        as(LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals("Lịch sử nội bộ chỉ dành cho bộ phận xử lý.", fails(403, () -> service.history(TICKET, 0, 20)).getMessage());
        verify(audit, never()).list(any(), anyInt(), anyInt());
    }
}
