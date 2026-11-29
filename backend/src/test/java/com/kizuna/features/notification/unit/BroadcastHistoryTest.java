package com.kizuna.features.notification.unit;

import com.kizuna.features.notification.repository.NotificationDispatchRepository.HistoryFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Lịch sử gửi thông báo nhóm - NotificationBroadcastService.history(...). (spec 012 FR-013)
 * Lọc theo ngày (giờ Việt Nam), trạng thái, kênh, vai trò nhận, tìm tiêu đề; phân trang mặc định 20, tối đa 50.
 */
class BroadcastHistoryTest extends BroadcastUnitTestBase {

    private HistoryFilter filterUsed(int page, int size) {
        var captor = ArgumentCaptor.forClass(HistoryFilter.class);
        verify(dispatches).history(captor.capture(), eq(page), eq(size));
        return captor.getValue();
    }

    private void noQuery() { verify(dispatches, never()).history(any(), anyInt(), anyInt()); }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Không lọc, trang 0 cỡ 20 -> trả danh sách đợt gửi, tổng số, số trang; mỗi đợt có cờ hủy được")
    void utcid01_listAll() {
        as(ADMIN_ACTOR);
        when(dispatches.historyCount(any())).thenReturn(41L);
        when(dispatches.history(any(), eq(0), eq(20))).thenReturn(List.of(storedTutors(UUID.randomUUID(), MANAGER, NOW.plusDays(1), null, "SCHEDULED")));

        var page = service.history(null, null, null, null, null, null, 0, 20);

        assertEquals(41L, page.totalElements());
        assertEquals(3L, page.totalPages());
        assertEquals("Đã lên lịch", page.items().get(0).get("statusLabel"));
        assertEquals(true, page.items().get(0).get("canCancel"));
        assertEquals(new HistoryFilter(null, null, null, null, null, null), filterUsed(0, 20));
    }

    @Test @DisplayName("UTCID02: Lọc từ 01/11 đến 09/11 -> từ 00:00 ngày 01/11 đến trước 00:00 ngày 10/11 (giờ Việt Nam)")
    void utcid02_dateRange() {
        as(ADMIN_ACTOR);
        service.history(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 9), null, null, null, null, 0, 20);
        var f = filterUsed(0, 20);
        assertEquals(OffsetDateTime.parse("2026-11-01T00:00:00+07:00"), f.from());
        assertEquals(OffsetDateTime.parse("2026-11-10T00:00:00+07:00"), f.to());
    }

    @Test @DisplayName("UTCID03: Lọc trạng thái Hoàn tất, kênh Email, vai trò Gia sư, tìm tiêu đề có khoảng trắng -> truyền đúng bộ lọc, tiêu đề đã bỏ khoảng trắng")
    void utcid03_filters() {
        as(MANAGER_ACTOR);
        service.history(null, null, "COMPLETED", "EMAIL", "ROLE_TUTOR", "  Bảo trì  ", 0, 20);
        assertEquals(new HistoryFilter(null, null, "COMPLETED", "EMAIL", "ROLE_TUTOR", "Bảo trì"), filterUsed(0, 20));
    }

    @Test @DisplayName("UTCID04: Ô tìm tiêu đề chỉ có khoảng trắng -> coi như không tìm")
    void utcid04_blankTitle() {
        as(ADMIN_ACTOR);
        service.history(null, null, null, null, null, "   ", 0, 20);
        assertNull(filterUsed(0, 20).title());
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID05: Cỡ trang 50 (biên trên) -> hợp lệ")
    void utcid05_size50() {
        as(ADMIN_ACTOR);
        service.history(null, null, null, null, null, null, 0, 50);
        filterUsed(0, 50);
    }

    @Test @DisplayName("UTCID06: Cỡ trang 51 (vượt biên) -> 400")
    void utcid06_size51() {
        as(ADMIN_ACTOR);
        assertEquals(INVALID, fails(400, () -> service.history(null, null, null, null, null, null, 0, 51)).getMessage());
        noQuery();
    }

    @Test @DisplayName("UTCID07: Cỡ trang 0 (dưới biên) -> 400")
    void utcid07_size0() {
        as(ADMIN_ACTOR);
        fails(400, () -> service.history(null, null, null, null, null, null, 0, 0));
        noQuery();
    }

    @Test @DisplayName("UTCID08: Từ ngày trùng đến ngày (biên) -> hợp lệ, lấy trọn một ngày")
    void utcid08_sameDay() {
        as(ADMIN_ACTOR);
        service.history(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 9), null, null, null, null, 0, 20);
        assertEquals(OffsetDateTime.parse("2026-11-10T00:00:00+07:00"), filterUsed(0, 20).to());
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID09: Số trang âm -> 400")
    void utcid09_negativePage() {
        as(ADMIN_ACTOR);
        fails(400, () -> service.history(null, null, null, null, null, null, -1, 20));
        noQuery();
    }

    @Test @DisplayName("UTCID10: Từ ngày sau đến ngày -> 400 'Ngày bắt đầu phải trước ngày kết thúc.'")
    void utcid10_fromAfterTo() {
        as(ADMIN_ACTOR);
        assertEquals("Ngày bắt đầu phải trước ngày kết thúc.",
                fails(400, () -> service.history(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 9), null, null, null, null, 0, 20)).getMessage());
        noQuery();
    }

    @Test @DisplayName("UTCID11: Trạng thái không có trong danh mục ('DONE') -> 400")
    void utcid11_unknownStatus() {
        as(ADMIN_ACTOR);
        assertEquals(INVALID, fails(400, () -> service.history(null, null, "DONE", null, null, null, 0, 20)).getMessage());
        noQuery();
    }

    @Test @DisplayName("UTCID12: Kênh không có trong danh mục ('SMS') -> 400")
    void utcid12_unknownChannel() {
        as(ADMIN_ACTOR);
        fails(400, () -> service.history(null, null, null, "SMS", null, null, 0, 20));
        noQuery();
    }

    @Test @DisplayName("UTCID13: Vai trò không có trong danh mục ('ROLE_GUEST') -> 400")
    void utcid13_unknownRole() {
        as(ADMIN_ACTOR);
        fails(400, () -> service.history(null, null, null, null, "ROLE_GUEST", null, 0, 20));
        noQuery();
    }

    @Test @DisplayName("UTCID14: Tài khoản không phải Quản trị viên / Quản lý -> 403")
    void utcid14_notSender() {
        notSender();
        assertEquals(NOT_SENDER, fails(403, () -> service.history(null, null, null, null, null, null, 0, 20)).getMessage());
        noQuery();
    }

    @Test @DisplayName("UTCID15: Cơ sở dữ liệu lỗi -> 503")
    void utcid15_databaseError() {
        as(ADMIN_ACTOR);
        when(dispatches.historyCount(any())).thenThrow(dbDown());
        assertEquals(UNAVAILABLE, fails(503, () -> service.history(null, null, null, null, null, null, 0, 20)).getMessage());
    }
}
