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
 * Unit test FE-10: Tổng quan của nhân viên hỗ trợ - SupportTicketServiceImpl.dashboard(category, view, priority)
 * và tình hình chung của Quản lý - overview(). Tổng quan đếm yêu cầu đang mở theo 7 nhóm (nhóm chưa có yêu cầu = 0),
 * hàng đợi 5 yêu cầu lọc được theo nhóm, "của tôi", "quá hạn", mức ưu tiên.
 */
class TicketDashboardTest extends TicketServiceTestBase {

    @SuppressWarnings("unchecked")
    private static Map<String, Long> counts(Map<String, Object> dashboard) { return (Map<String, Long>) dashboard.get("countsByCategory"); }

    @Test @DisplayName("UTCID01: Nhân viên mở tổng quan -> đủ 7 nhóm (nhóm không có yêu cầu = 0), tổng đang mở, hàng đợi 5 yêu cầu kèm hạn phản hồi")
    void utcid01_dashboard() {
        as(CS_ACTOR);
        when(tickets.activeCounts()).thenReturn(List.of(Map.of("category", "BILLING", "total", 4L), Map.of("category", "ACCOUNT", "total", 2L)));
        rows(row("OPEN", "URGENT", OffsetDateTime.now().minusHours(2)));
        when(tickets.slaMetrics(CS)).thenReturn(Map.of("overdue", 1L));

        var d = service.dashboard(null, null, null);

        assertEquals(7, counts(d).size());
        assertEquals(4L, counts(d).get("BILLING"));
        assertEquals(0L, counts(d).get("TECHNICAL"));
        assertEquals(6L, d.get("totalActive"));
        assertEquals(1L, d.get("queueTotal"));
        @SuppressWarnings("unchecked") var first = ((List<Map<String, Object>>) d.get("queue")).get(0);
        assertEquals(true, first.get("overdue"));
        assertEquals("t.status IN ('OPEN','IN_PROGRESS','ESCALATED')", lastWhere);
        verify(tickets).listWithTotal(anyString(), anyList(), eq(0), eq(5), eq(false), eq(true));
    }

    @Test @DisplayName("UTCID02: Lọc nhóm Thanh toán, 'của tôi', ưu tiên Khẩn cấp -> hàng đợi lọc đúng, số đếm theo nhóm giữ nguyên")
    void utcid02_filters() {
        as(CS_ACTOR);
        var d = service.dashboard("BILLING", "MINE", "URGENT");
        assertEquals("t.status IN ('OPEN','IN_PROGRESS','ESCALATED') AND t.category::text=? AND t.assigned_to=? AND t.priority::text=?", lastWhere);
        assertEquals(List.of("BILLING", CS, "URGENT"), lastArgs);
        assertEquals("MINE", d.get("selectedView"));
    }

    @Test @DisplayName("UTCID03: Lọc 'quá hạn' -> thêm điều kiện quá hạn phản hồi")
    void utcid03_overdueView() {
        as(CS_ACTOR);
        service.dashboard(null, "OVERDUE", null);
        assertTrue(lastWhere.endsWith(SupportTicketSla.OVERDUE_SQL));
    }

    @Test @DisplayName("UTCID04: Nhóm không có trong danh mục -> 400")
    void utcid04_unknownCategory() {
        as(CS_ACTOR);
        assertEquals("Lựa chọn chưa hợp lệ. Vui lòng kiểm tra lại.", fails(400, () -> service.dashboard("SHOPPING", null, null)).getMessage());
    }

    @Test @DisplayName("UTCID05: Học viên mở tổng quan của nhân viên -> 403 'Chỉ nhân viên hỗ trợ được xem tổng quan này.'")
    void utcid05_learnerDenied() {
        as(LEARNER_ACTOR);
        assertEquals("Chỉ nhân viên hỗ trợ được xem tổng quan này.", fails(403, () -> service.dashboard(null, null, null)).getMessage());
    }

    @Test @DisplayName("UTCID06: Quản lý xem tình hình chung -> trả số liệu tổng hợp")
    void utcid06_managerOverview() {
        as(MANAGER_ACTOR);
        when(tickets.overview()).thenReturn(Map.of("waiting", 9L, "overdue", 2L));
        assertEquals(9L, service.overview().get("waiting"));
    }

    @Test @DisplayName("UTCID07: Nhân viên hỗ trợ xem tình hình chung của Quản lý -> 403 'Chỉ Quản lý được xem tình hình yêu cầu hỗ trợ.'")
    void utcid07_csOverviewDenied() {
        as(CS_ACTOR);
        assertEquals("Chỉ Quản lý được xem tình hình yêu cầu hỗ trợ.", fails(403, service::overview).getMessage());
    }
}
