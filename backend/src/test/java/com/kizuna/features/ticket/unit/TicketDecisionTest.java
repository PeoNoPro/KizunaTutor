package com.kizuna.features.ticket.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Quản lý lưu hướng giải quyết - SupportTicketCommandExecutor.command(id, "decision", Command).
 * Căn cứ: spec 010 FR-010 (chỉ quản lý được chọn xử lý), FR-011 (nội dung 1–10.000 ký tự), FR-012, FR-013, FR-018.
 */
class TicketDecisionTest extends TicketUnitTestBase {

    @Test @DisplayName("UTCID01: Escalated manager saves a decision -> decision saved, stays Escalated, SAVE_DECISION logged, staff notified")
    void utcid01_saveDecision() {
        as(MANAGER_ACTOR);
        var t = ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        executor.command(TICKET, "decision", decision("Đồng ý hoàn tiền lần trừ thứ hai."));

        verify(tickets).decision(ESCALATION, MANAGER, "Đồng ý hoàn tiền lần trừ thứ hai.");
        assertEquals("ESCALATED", t.get("status"));
        verify(audit).append(eq(TICKET), eq(MANAGER), eq("SAVE_DECISION"), eq(VERSION + 1), any(), any(), eq("Đồng ý hoàn tiền lần trừ thứ hai."));
        verify(notifier).command(t, "decision", MANAGER);
    }

    @Test @DisplayName("UTCID02: Decision 10,001 characters (over boundary) -> 400")
    void utcid02_text10001() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        assertEquals(INVALID_TEXT, fails(400, () -> executor.command(TICKET, "decision", decision(chars(10_001)))).getMessage());
        verify(tickets, never()).decision(any(), any(), any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID03: Decision not entered -> 400")
    void utcid03_blankText() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        fails(400, () -> executor.command(TICKET, "decision", decision("")));
        verify(tickets, never()).decision(any(), any(), any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID04: Support staff changed the recipient to another manager while drafting -> 403 'Bạn không còn phụ trách yêu cầu này.'")
    void utcid04_recipientChanged() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(OTHER_MANAGER);
        assertEquals("Bạn không còn phụ trách yêu cầu này.", fails(403, () -> executor.command(TICKET, "decision", decision("Đồng ý"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID05: No pending escalation left (already returned) -> 409")
    void utcid05_noPendingEscalation() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        when(tickets.escalation(eq(TICKET), anyBoolean())).thenReturn(List.of());
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "decision", decision("Đồng ý"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID06: Support staff saves a decision instead of the manager -> 403")
    void utcid06_csCannotDecide() {
        as(CS_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        assertEquals(NO_PERMISSION, fails(403, () -> executor.command(TICKET, "decision", decision("Đồng ý"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID07: Ticket already returned to In progress -> 409")
    void utcid07_notEscalatedAnymore() {
        as(MANAGER_ACTOR);
        ticket("IN_PROGRESS", CS, MANAGER);
        assertEquals(STATE_CHANGED, fails(409, () -> executor.command(TICKET, "decision", decision("Đồng ý"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Stale version -> 409")
    void utcid08_staleVersion() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        var stale = new com.kizuna.features.ticket.dto.SupportTicketRequests.Command(VERSION - 1, null, null, null, null, null, "Đồng ý", null);
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "decision", stale)).getMessage());
        nothingSaved();
    }
}
