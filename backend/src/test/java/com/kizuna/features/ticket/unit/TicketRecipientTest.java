package com.kizuna.features.ticket.unit;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.ticket.dto.SupportTicketRequests.Command;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Nhân viên hỗ trợ đổi quản lý nhận yêu cầu đã chuyển cấp - SupportTicketCommandExecutor.command(id, "recipient", Command).
 * Lý do đổi 1–10.000 ký tự; quản lý mới phải còn hoạt động và khác quản lý hiện tại.
 */
class TicketRecipientTest extends TicketUnitTestBase {
    private static final String RECIPIENT_INVALID = "Người nhận không còn hoạt động hoặc không phù hợp.";
    private static final String CHECK_INPUT = "Vui lòng kiểm tra lựa chọn và thông tin đã nhập.";

    @Test @DisplayName("UTCID01: Nhân viên hỗ trợ đổi sang quản lý khác kèm lý do -> lưu người nhận mới, ghi REASSIGN_MANAGER, báo quản lý")
    void utcid01_changeRecipient() {
        as(CS_ACTOR);
        var t = ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);

        executor.command(TICKET, "recipient", recipient(OTHER_MANAGER, "Quản lý A đang nghỉ phép."));

        verify(actors).recipient(OTHER_MANAGER, "ROLE_MANAGER");
        verify(tickets).recipient(ESCALATION, OTHER_MANAGER);
        assertEquals(OTHER_MANAGER, t.get("escalated_to"));
        assertEquals("ESCALATED", t.get("status"));
        verify(audit).append(eq(TICKET), eq(CS), eq("REASSIGN_MANAGER"), eq(VERSION + 1), any(), any(), eq("Quản lý A đang nghỉ phép."));
        verify(notifier).command(t, "recipient", MANAGER);
    }

    @Test @DisplayName("UTCID02: Lý do 10.001 ký tự (vượt biên) -> 400, không đổi")
    void utcid02_reason10001() {
        as(CS_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        assertEquals(INVALID_TEXT, fails(400, () -> executor.command(TICKET, "recipient", recipient(OTHER_MANAGER, chars(10_001)))).getMessage());
        verify(tickets, never()).recipient(any(), any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID03: Lý do chỉ có khoảng trắng -> 400")
    void utcid03_blankReason() {
        as(CS_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        assertEquals(INVALID_TEXT, fails(400, () -> executor.command(TICKET, "recipient", recipient(OTHER_MANAGER, "   "))).getMessage());
        verify(tickets, never()).recipient(any(), any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID04: Chọn lại đúng quản lý đang nhận -> 400 'Vui lòng kiểm tra lựa chọn và thông tin đã nhập.'")
    void utcid04_sameManager() {
        as(CS_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        assertEquals(CHECK_INPUT, fails(400, () -> executor.command(TICKET, "recipient", recipient(MANAGER, "Lý do"))).getMessage());
        verify(tickets, never()).recipient(any(), any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID05: Quản lý mới đã bị khóa hoặc không phải quản lý -> 400 'Người nhận không còn hoạt động hoặc không phù hợp.'")
    void utcid05_inactiveManager() {
        as(CS_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        UUID locked = UUID.randomUUID();
        doThrow(new BusinessException(400, RECIPIENT_INVALID)).when(actors).recipient(locked, "ROLE_MANAGER");
        assertEquals(RECIPIENT_INVALID, fails(400, () -> executor.command(TICKET, "recipient", recipient(locked, "Lý do"))).getMessage());
        verify(tickets, never()).recipient(any(), any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID06: Không chọn quản lý mới -> 400")
    void utcid06_noManager() {
        as(CS_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        doThrow(new BusinessException(400, RECIPIENT_INVALID)).when(actors).recipient(isNull(), eq("ROLE_MANAGER"));
        assertEquals(RECIPIENT_INVALID, fails(400, () -> executor.command(TICKET, "recipient", recipient(null, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID07: Yêu cầu chưa chuyển quản lý (Đang xử lý) -> 409")
    void utcid07_notEscalated() {
        as(CS_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals(STATE_CHANGED, fails(409, () -> executor.command(TICKET, "recipient", recipient(OTHER_MANAGER, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Quản lý đang nhận tự đổi người nhận -> 403")
    void utcid08_managerCannotChangeRecipient() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        assertEquals(NO_PERMISSION, fails(403, () -> executor.command(TICKET, "recipient", recipient(OTHER_MANAGER, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID09: Phiên bản đã cũ -> 409")
    void utcid09_staleVersion() {
        as(CS_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        Command stale = new Command(VERSION - 1, null, OTHER_MANAGER, null, "Lý do", null, null, null);
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "recipient", stale)).getMessage());
        nothingSaved();
    }
}
