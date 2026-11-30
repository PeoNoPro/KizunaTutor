package com.kizuna.features.ticket.unit;

import com.kizuna.features.ticket.service.SupportTicketSla;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Danh sách yêu cầu hỗ trợ - SupportTicketServiceImpl.list(status, category, priority, assignedTo, q, overdue, page, size).
 * Người gửi chỉ thấy yêu cầu của mình (kèm đoạn đầu nội dung); Quản lý chỉ thấy yêu cầu chuyển cho mình; nhân viên thấy tất cả kèm thời hạn phản hồi.
 * Tìm theo tiêu đề, tên người gửi hoặc mã yêu cầu (từ 4 ký tự, có thể gõ #); từ khóa tối đa 100 ký tự; trang 1–50.
 */
class TicketListTest extends TicketServiceTestBase {

    private Map<String, Object> list(List<String> status, String category, String priority, UUID assignee, String q, boolean overdue, int size) {
        return service.list(status, category, priority, assignee, q, overdue, 0, size);
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Học viên xem danh sách -> chỉ yêu cầu của mình, có đoạn đầu nội dung, không có thông tin nội bộ")
    void utcid01_learnerOwnTickets() {
        as(LEARNER_ACTOR);
        rows(row("IN_PROGRESS", "MEDIUM", null));

        var item = items(list(null, null, null, null, null, false, 20)).get(0);

        assertEquals("true AND t.user_id=?", lastWhere);
        assertEquals(List.of(OWNER), lastArgs);
        verify(tickets).listWithTotal(anyString(), anyList(), eq(0), eq(20), eq(true), eq(false));
        assertEquals("Tôi nhập đúng mật khẩu nhưng…", item.get("descriptionPreview"));
        assertEquals("Đang xử lý", item.get("statusLabel"));
        assertFalse(item.containsKey("requesterDisplayName"));
        assertFalse(item.containsKey("responseDueAt"));
    }

    @Test @DisplayName("UTCID02: Quản lý xem danh sách -> chỉ yêu cầu được chuyển cho mình")
    void utcid02_managerEscalatedOnly() {
        as(MANAGER_ACTOR);
        list(null, null, null, null, null, false, 20);
        assertEquals("true AND t.escalated_to=?", lastWhere);
        assertEquals(List.of(MANAGER), lastArgs);
    }

    @Test @DisplayName("UTCID03: Nhân viên lọc trạng thái, nhóm, mức ưu tiên -> truyền đúng bộ lọc")
    void utcid03_csFilters() {
        as(CS_ACTOR);
        list(List.of("OPEN", "IN_PROGRESS"), "BILLING", "HIGH", null, null, false, 20);
        assertEquals("true AND t.status::text IN (?,?) AND t.category::text=? AND t.priority::text=?", lastWhere);
        assertEquals(List.of("OPEN", "IN_PROGRESS", "BILLING", "HIGH"), lastArgs);
    }

    @Test @DisplayName("UTCID04: Nhân viên xem yêu cầu Cao chờ 2 giờ -> có tên người gửi, hạn phản hồi = chờ + 4 giờ, chưa quá hạn")
    void utcid04_csSeesSlaNotOverdue() {
        as(CS_ACTOR);
        var since = OffsetDateTime.now().minusHours(2);
        rows(row("IN_PROGRESS", "HIGH", since));

        var item = items(list(null, null, null, null, null, false, 20)).get(0);

        assertEquals("Học viên A", item.get("requesterDisplayName"));
        assertEquals(since.plusHours(4), item.get("responseDueAt"));
        assertEquals(false, item.get("overdue"));
    }

    @Test @DisplayName("UTCID05: Nhân viên xem yêu cầu Khẩn cấp chờ 2 giờ -> quá hạn (hạn 1 giờ)")
    void utcid05_csSeesOverdue() {
        as(CS_ACTOR);
        rows(row("OPEN", "URGENT", OffsetDateTime.now().minusHours(2)));
        assertEquals(true, items(list(null, null, null, null, null, false, 20)).get(0).get("overdue"));
    }

    @Test @DisplayName("UTCID06: Yêu cầu đã giải quyết -> không tính thời gian chờ")
    void utcid06_resolvedHasNoSla() {
        as(CS_ACTOR);
        rows(row("RESOLVED", "HIGH", OffsetDateTime.now().minusHours(9)));
        assertFalse(items(list(null, null, null, null, null, false, 20)).get(0).containsKey("responseDueAt"));
    }

    @Test @DisplayName("UTCID07: Tìm theo mã yêu cầu '#1A2B3C4D' -> tìm cả tiêu đề, tên người gửi và 8 ký tự đầu của mã")
    void utcid07_searchByCode() {
        as(CS_ACTOR);
        list(null, null, null, null, "#1A2B3C4D", false, 20);
        assertTrue(lastWhere.contains("left(t.ticket_id::text,?)=?"));
        assertEquals(List.of("#1a2b3c4d", "#1a2b3c4d", 8, "1a2b3c4d"), lastArgs);
    }

    @Test @DisplayName("UTCID08: Tìm chữ thường 'lớp' -> chỉ tìm tiêu đề và tên người gửi, không tìm theo mã")
    void utcid08_searchByText() {
        as(CS_ACTOR);
        list(null, null, null, null, "  Lớp ", false, 20);
        assertFalse(lastWhere.contains("left(t.ticket_id"));
        assertEquals(List.of("lớp", "lớp"), lastArgs);
    }

    @Test @DisplayName("UTCID09: Nhân viên lọc theo người phụ trách và chỉ yêu cầu quá hạn -> thêm đúng điều kiện")
    void utcid09_csAssigneeAndOverdue() {
        as(CS_ACTOR);
        list(null, null, null, CS, null, true, 20);
        assertTrue(lastWhere.startsWith("true AND t.assigned_to=? AND "));
        assertTrue(lastWhere.endsWith(SupportTicketSla.OVERDUE_SQL));
        assertEquals(List.of(CS), lastArgs);
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID10: Từ khóa 101 ký tự (vượt biên) -> 400 'Từ khóa tìm kiếm tối đa 100 ký tự.'")
    void utcid10_query101() {
        as(CS_ACTOR);
        assertEquals("Từ khóa tìm kiếm tối đa 100 ký tự.", fails(400, () -> list(null, null, null, null, "a".repeat(101), false, 20)).getMessage());
    }

    @Test @DisplayName("UTCID11: Cỡ trang 51 (vượt biên) -> 400 'Thông tin phân trang chưa hợp lệ.'")
    void utcid11_size51() {
        as(CS_ACTOR);
        assertEquals("Thông tin phân trang chưa hợp lệ.", fails(400, () -> list(null, null, null, null, null, false, 51)).getMessage());
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID12: Trạng thái không có trong danh mục ('DONE') -> 400")
    void utcid12_unknownStatus() {
        as(CS_ACTOR);
        assertEquals("Lựa chọn chưa hợp lệ. Vui lòng kiểm tra lại.", fails(400, () -> list(List.of("DONE"), null, null, null, null, false, 20)).getMessage());
    }

    @Test @DisplayName("UTCID13: Học viên lọc theo người phụ trách -> 403 'Bạn không có quyền lọc theo nhân viên.'")
    void utcid13_learnerFiltersAssignee() {
        as(LEARNER_ACTOR);
        assertEquals("Bạn không có quyền lọc theo nhân viên.", fails(403, () -> list(null, null, null, CS, null, false, 20)).getMessage());
    }

    @Test @DisplayName("UTCID14: Học viên lọc yêu cầu quá hạn -> 403 'Bạn không có quyền lọc theo thời hạn phản hồi.'")
    void utcid14_learnerFiltersOverdue() {
        as(LEARNER_ACTOR);
        assertEquals("Bạn không có quyền lọc theo thời hạn phản hồi.", fails(403, () -> list(null, null, null, null, null, true, 20)).getMessage());
    }

    // ---------- Đếm theo trạng thái cho các tab (counts) ----------

    @Test @DisplayName("UTCID15: Nhân viên đếm yêu cầu cho các tab -> đủ 5 trạng thái, trạng thái chưa có yêu cầu bằng 0")
    void utcid15_countsAllStatuses() {
        as(CS_ACTOR);
        when(tickets.counts(anyString(), anyList())).thenReturn(Map.of("OPEN", 3L, "IN_PROGRESS", 5L));
        var counts = service.counts(null, null, null, null, false);
        assertEquals(5, counts.size());
        assertEquals(3L, counts.get("OPEN"));
        assertEquals(0L, counts.get("CLOSED"));
    }
}
