package com.kizuna.features.ticket.unit;

import com.kizuna.features.ticket.dto.SupportTicketRequests.Message;
import com.kizuna.features.ticket.service.TicketAttachmentValidator.ValidatedFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Gửi trao đổi trên yêu cầu hỗ trợ - SupportTicketCommandExecutor.message(id, Message, files).
 * Căn cứ: spec 010 FR-007 (trao đổi công khai 1–10.000 ký tự khi chưa đóng), FR-005, FR-017, FR-018, FR-020.
 */
class TicketMessageTest extends TicketUnitTestBase {

    @BeforeEach
    void setUp() { when(messages.append(any(), any(), any())).thenReturn(UUID.randomUUID()); }

    private static Message msg(String text) { return new Message(VERSION, text); }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Requester replies to an In progress ticket -> message saved, status kept, MESSAGE_SENT logged, staff notified")
    void utcid01_ownerReplies() {
        as(LEARNER_ACTOR);
        var t = ticket("IN_PROGRESS", CS, null);
        executor.message(TICKET, msg("Em đã thử lại nhưng vẫn lỗi."), List.of());

        verify(messages).append(TICKET, OWNER, "Em đã thử lại nhưng vẫn lỗi.");
        assertEquals("IN_PROGRESS", t.get("status"));
        verify(tickets).save(t);
        verify(audit).append(eq(TICKET), eq(OWNER), eq("MESSAGE_SENT"), eq(VERSION + 1), any(), any(), isNull());
        verify(notifier).message(t, true);
    }

    @Test @DisplayName("UTCID02: Requester replies to a Resolved ticket -> reopened as In progress")
    void utcid02_ownerReopensResolved() {
        as(LEARNER_ACTOR);
        var t = ticket("RESOLVED", CS, null);
        executor.message(TICKET, msg("Vẫn chưa được ạ."), List.of());
        assertEquals("IN_PROGRESS", t.get("status"));
    }

    @Test @DisplayName("UTCID03: Support staff replies to an Open ticket -> auto-claimed (assignee = staff, In progress)")
    void utcid03_csReplyClaimsOpenTicket() {
        as(CS_ACTOR);
        var t = ticket("OPEN", null, null);
        executor.message(TICKET, msg("Chào bạn, mình kiểm tra ngay."), List.of());

        assertEquals(CS, t.get("assigned_to"));
        assertEquals("IN_PROGRESS", t.get("status"));
        verify(audit).append(eq(TICKET), eq(CS), eq("MESSAGE_SENT"), anyLong(), any(), any(), eq("Tự nhận xử lý khi trả lời"));
        verify(notifier).message(t, false);
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID04: Message 10,001 characters (over boundary) -> 400")
    void utcid04_text10001() {
        as(LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals(INVALID_TEXT, fails(400, () -> executor.message(TICKET, msg(chars(10_001)), List.of())).getMessage());
        verify(messages, never()).append(any(), any(), any());
        nothingSaved();
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID05: Message contains only spaces / line breaks -> 400")
    void utcid05_blankText() {
        as(LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals(INVALID_TEXT, fails(400, () -> executor.message(TICKET, msg(" \n\t "), List.of())).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID06: Stale version (someone just updated the ticket) -> 409, nothing saved")
    void utcid06_staleVersion() {
        as(LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals(STALE, fails(409, () -> executor.message(TICKET, new Message(VERSION - 1, "Nội dung"), List.of())).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID07: Version not sent -> 400 'Vui lòng tải lại yêu cầu trước khi thực hiện thao tác.'")
    void utcid07_missingVersion() {
        as(LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals(RELOAD, fails(400, () -> executor.message(TICKET, new Message(null, "Nội dung"), List.of())).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Ticket already closed -> 409 'Trạng thái yêu cầu đã thay đổi…'")
    void utcid08_closedTicket() {
        as(LEARNER_ACTOR);
        ticket("CLOSED", CS, null);
        assertEquals(STATE_CHANGED, fails(409, () -> executor.message(TICKET, msg("Nội dung"), List.of())).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID09: Another learner (not the requester) -> 404, other user's ticket not exposed")
    void utcid09_otherLearner() {
        as(OTHER_LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals(NOT_FOUND, fails(404, () -> executor.message(TICKET, msg("Nội dung"), List.of())).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID10: Escalated manager posts a public message -> 403 (manager only records an internal decision)")
    void utcid10_managerCannotMessage() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        assertEquals(NO_PERMISSION, fails(403, () -> executor.message(TICKET, msg("Nội dung"), List.of())).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID11: Ticket does not exist -> 404")
    void utcid11_missingTicket() {
        as(LEARNER_ACTOR);
        assertEquals(NOT_FOUND, fails(404, () -> executor.message(TICKET, msg("Nội dung"), List.of())).getMessage());
        nothingSaved();
    }

    // ---------- Bổ sung: gia sư là người gửi yêu cầu (spec 010 FR-017, UC-46/47) ----------

    @Test @DisplayName("UTCID12: Tutor replies to own In progress ticket -> message saved, status kept, staff notified")
    void utcid12_tutorReplies() {
        as(TUTOR_ACTOR);
        var t = ticket("IN_PROGRESS", CS, null);
        executor.message(TICKET, msg("Tôi gửi thêm ảnh chụp màn hình."), List.of());
        verify(messages).append(TICKET, OWNER, "Tôi gửi thêm ảnh chụp màn hình.");
        assertEquals("IN_PROGRESS", t.get("status"));
        verify(notifier).message(t, true);
    }

}
