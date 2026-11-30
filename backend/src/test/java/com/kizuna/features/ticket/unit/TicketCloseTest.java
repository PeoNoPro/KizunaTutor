package com.kizuna.features.ticket.unit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Đóng yêu cầu - SupportTicketCommandExecutor.command(id, "close", Command).
 * Căn cứ: spec 010 FR-008 (chỉ chủ yêu cầu đóng khi đã giải quyết; đã đóng thì không thao tác tiếp), FR-013, FR-017, FR-018.
 */
class TicketCloseTest extends TicketUnitTestBase {

    @Test @DisplayName("UTCID01: Learner closes own Resolved ticket -> Closed, CLOSE logged, staff notified")
    void utcid01_learnerCloses() {
        as(LEARNER_ACTOR);
        var t = ticket("RESOLVED", CS, null);
        executor.command(TICKET, "close", cmd(VERSION));

        assertEquals("CLOSED", t.get("status"));
        verify(tickets).save(t);
        verify(audit).append(eq(TICKET), eq(OWNER), eq("CLOSE"), eq(VERSION + 1), any(), any(), isNull());
        verify(notifier).command(t, "close", null);
    }

    @Test @DisplayName("UTCID02: Tutor closes own Resolved ticket -> Closed")
    void utcid02_tutorCloses() {
        as(TUTOR_ACTOR);
        var t = ticket("RESOLVED", CS, null);
        executor.command(TICKET, "close", cmd(VERSION));
        assertEquals("CLOSED", t.get("status"));
    }

    @Test @DisplayName("UTCID03: Close while still In progress -> 409")
    void utcid03_notResolvedYet() {
        as(LEARNER_ACTOR);
        ticket("IN_PROGRESS", CS, null);
        assertEquals(STATE_CHANGED, fails(409, () -> executor.command(TICKET, "close", cmd(VERSION))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID04: Ticket already closed -> 409")
    void utcid04_alreadyClosed() {
        as(LEARNER_ACTOR);
        ticket("CLOSED", CS, null);
        fails(409, () -> executor.command(TICKET, "close", cmd(VERSION)));
        nothingSaved();
    }

    @Test @DisplayName("UTCID05: Support staff closes on behalf of requester -> 403")
    void utcid05_csCannotClose() {
        as(CS_ACTOR);
        ticket("RESOLVED", CS, null);
        assertEquals(NO_PERMISSION, fails(403, () -> executor.command(TICKET, "close", cmd(VERSION))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID06: Another learner closes a ticket that is not theirs -> 404")
    void utcid06_otherLearner() {
        as(OTHER_LEARNER_ACTOR);
        ticket("RESOLVED", CS, null);
        assertEquals(NOT_FOUND, fails(404, () -> executor.command(TICKET, "close", cmd(VERSION))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID07: Stale version (staff just replied) -> 409")
    void utcid07_staleVersion() {
        as(LEARNER_ACTOR);
        ticket("RESOLVED", CS, null);
        assertEquals(STALE, fails(409, () -> executor.command(TICKET, "close", cmd(VERSION - 1))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID08: Unknown action ('archive') -> 403, nothing changed")
    void utcid08_unknownAction() {
        as(LEARNER_ACTOR);
        ticket("RESOLVED", CS, null);
        assertEquals(NO_PERMISSION, fails(403, () -> executor.command(TICKET, "archive", cmd(VERSION))).getMessage());
        nothingSaved();
    }

}
