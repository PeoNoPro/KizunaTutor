package com.kizuna.features.ticket.unit;

import com.kizuna.core.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Chuyển cấp cho quản lý - SupportTicketCommandExecutor.command(id, "escalate", Command).
 * Căn cứ: spec 010 FR-009 (quản lý nhận còn hoạt động, lý do và tóm tắt 1–10.000 ký tự), FR-010, FR-013, FR-018.
 */
class TicketEscalateTest extends TicketUnitTestBase {
    private static final String RECIPIENT_INVALID = "Người nhận không còn hoạt động hoặc không phù hợp.";

    @Test @DisplayName("UTCID01: Support staff escalates an In progress ticket to an active manager -> Escalated, escalation saved, ESCALATE logged")
    void utcid01_escalate() {
        as(CS_ACTOR);
        var t = ticket("IN_PROGRESS", CS, null);
        executor.command(TICKET, "escalate", escalate(MANAGER, "Cần hoàn tiền ngoài chính sách.", "Đã kiểm tra giao dịch, bị trừ 2 lần."));

        verify(actors).recipient(MANAGER, "ROLE_MANAGER");
        verify(tickets).escalate(TICKET, CS, MANAGER, "Cần hoàn tiền ngoài chính sách.", "Đã kiểm tra giao dịch, bị trừ 2 lần.");
        assertEquals("ESCALATED", t.get("status"));
        assertEquals(MANAGER, t.get("escalated_to"));
        assertEquals(true, t.get("is_escalated"));
        verify(audit).append(eq(TICKET), eq(CS), eq("ESCALATE"), eq(VERSION + 1), any(), any(), eq("Cần hoàn tiền ngoài chính sách."));
        verify(notifier).command(t, "escalate", null);
    }

    @Test @DisplayName("UTCID02: Reason 10,001 characters (over boundary) -> 400, not escalated")
    void utcid02_reason10001() {
        as(CS_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals(INVALID_TEXT, fails(400, () -> executor.command(TICKET, "escalate", escalate(MANAGER, chars(10_001), "Tóm tắt"))).getMessage());
        verify(tickets, never()).escalate(any(), any(), any(), any(), any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID03: Handling summary not entered -> 400")
    void utcid03_blankSummary() {
        as(CS_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        fails(400, () -> executor.command(TICKET, "escalate", escalate(MANAGER, "Lý do", " ")));
        verify(tickets, never()).escalate(any(), any(), any(), any(), any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID04: No manager selected -> 400 'Người nhận không còn hoạt động hoặc không phù hợp.'")
    void utcid04_noManager() {
        as(CS_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        doThrow(new BusinessException(400, RECIPIENT_INVALID)).when(actors).recipient(isNull(), eq("ROLE_MANAGER"));
        assertEquals(RECIPIENT_INVALID, fails(400, () -> executor.command(TICKET, "escalate", escalate(null, "Lý do", "Tóm tắt"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID05: Recipient is locked or not a manager -> 400")
    void utcid05_inactiveManager() {
        as(CS_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        UUID locked = UUID.randomUUID();
        doThrow(new BusinessException(400, RECIPIENT_INVALID)).when(actors).recipient(locked, "ROLE_MANAGER");
        assertEquals(RECIPIENT_INVALID, fails(400, () -> executor.command(TICKET, "escalate", escalate(locked, "Lý do", "Tóm tắt"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID06: Ticket already escalated -> 409, no second escalation created")
    void utcid06_alreadyEscalated() {
        as(CS_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        fails(409, () -> executor.command(TICKET, "escalate", escalate(OTHER_MANAGER, "Lý do", "Tóm tắt")));
        verify(tickets, never()).escalate(any(), any(), any(), any(), any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID07: Requester escalates own ticket -> 403")
    void utcid07_ownerCannotEscalate() {
        as(LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals(NO_PERMISSION, fails(403, () -> executor.command(TICKET, "escalate", escalate(MANAGER, "Lý do", "Tóm tắt"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Stale version -> 409")
    void utcid08_staleVersion() {
        as(CS_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        var stale = new com.kizuna.features.ticket.dto.SupportTicketRequests.Command(VERSION - 1, null, MANAGER, null, "Lý do", "Tóm tắt", null, null);
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "escalate", stale)).getMessage());
        nothingSaved();
    }
}
