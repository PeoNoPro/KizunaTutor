package com.kizuna.features.ticket.unit;

import com.kizuna.features.ticket.dto.SupportTicketRequests.Command;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Quản lý trả hướng giải quyết về cho nhân viên hỗ trợ - SupportTicketCommandExecutor.command(id, "return", Command).
 * Điều kiện: quản lý đang được chuyển cấp đã lưu quyết định cho đúng lượt người nhận hiện tại.
 */
class TicketReturnTest extends TicketUnitTestBase {

    /** Lượt chuyển cấp đang chờ, quản lý decidedBy đã lưu quyết định ở lượt người nhận decisionRevision. */
    private Map<String, Object> decided(Object decidedBy, Object decisionRevision) {
        var e = pendingEscalation(MANAGER);
        e.put("decision_text", "Đồng ý hoàn tiền lần trừ thứ hai.");
        e.put("decision_by", decidedBy);
        e.put("decision_revision", decisionRevision);
        return e;
    }

    @Test @DisplayName("UTCID01: Quản lý đã lưu quyết định bấm trả về -> Đang xử lý, bỏ cờ chuyển cấp, ghi RETURN_RESOLUTION, báo nhân viên")
    void utcid01_returnResolution() {
        as(MANAGER_ACTOR);
        var t = ticket("ESCALATED", CS, MANAGER);
        decided(MANAGER, 1);

        executor.command(TICKET, "return", cmd(VERSION));

        verify(tickets).returned(ESCALATION);
        assertEquals("IN_PROGRESS", t.get("status"));
        assertEquals(false, t.get("is_escalated"));
        verify(tickets).save(t);
        verify(audit).append(eq(TICKET), eq(MANAGER), eq("RETURN_RESOLUTION"), eq(VERSION + 1), any(), any(), isNull());
        verify(notifier).command(t, "return", MANAGER);
    }

    @Test @DisplayName("UTCID02: Chưa lưu quyết định mà đã trả về -> 409")
    void utcid02_noDecisionYet() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(MANAGER);
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "return", cmd(VERSION))).getMessage());
        verify(tickets, never()).returned(any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID03: Quyết định do quản lý khác lưu (không phải người đang trả về) -> 409")
    void utcid03_decisionByAnotherManager() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        decided(OTHER_MANAGER, 1);
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "return", cmd(VERSION))).getMessage());
        verify(tickets, never()).returned(any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID04: Quyết định lưu từ lượt người nhận cũ (đã đổi người nhận sau đó) -> 409")
    void utcid04_decisionFromOldRecipientRevision() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        var e = decided(MANAGER, 1);
        e.put("recipient_revision", 2);
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "return", cmd(VERSION))).getMessage());
        verify(tickets, never()).returned(any());
        nothingSaved();
    }

    @Test @DisplayName("UTCID05: Nhân viên hỗ trợ tự trả về thay quản lý -> 403")
    void utcid05_csCannotReturn() {
        as(CS_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        decided(MANAGER, 1);
        assertEquals(NO_PERMISSION, fails(403, () -> executor.command(TICKET, "return", cmd(VERSION))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID06: Nhân viên hỗ trợ đã đổi người nhận sang quản lý khác -> 403 'Bạn không còn phụ trách yêu cầu này.'")
    void utcid06_recipientChanged() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        pendingEscalation(OTHER_MANAGER);
        assertEquals("Bạn không còn phụ trách yêu cầu này.", fails(403, () -> executor.command(TICKET, "return", cmd(VERSION))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID07: Không còn lượt chuyển cấp đang chờ -> 409")
    void utcid07_noPendingEscalation() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        when(tickets.escalation(eq(TICKET), anyBoolean())).thenReturn(List.of());
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "return", cmd(VERSION))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Yêu cầu đã được trả về Đang xử lý rồi -> 409")
    void utcid08_alreadyReturned() {
        as(MANAGER_ACTOR);
        ticket("IN_PROGRESS", CS, MANAGER);
        assertEquals(STATE_CHANGED, fails(409, () -> executor.command(TICKET, "return", cmd(VERSION))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID09: Phiên bản đã cũ -> 409")
    void utcid09_staleVersion() {
        as(MANAGER_ACTOR);
        ticket("ESCALATED", CS, MANAGER);
        decided(MANAGER, 1);
        Command stale = cmd(VERSION - 1);
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "return", stale)).getMessage());
        nothingSaved();
    }
}
