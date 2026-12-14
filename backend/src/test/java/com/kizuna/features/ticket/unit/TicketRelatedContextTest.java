package com.kizuna.features.ticket.unit;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.ticket.dto.SupportTicketRequests.Create;
import com.kizuna.features.ticket.repository.SupportTicketContextRepository;
import com.kizuna.features.ticket.service.SupportTicketRelatedContextService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-10: Kiểm tra thông tin liên quan khi gửi yêu cầu - SupportTicketRelatedContextService.validate(owner, Create).
 * Người gửi chỉ được gắn buổi học thử, gói hội viên, giao dịch thanh toán của chính mình (gói hội viên và giao dịch chỉ gia sư có).
 * Gắn cả gói và giao dịch thì hai thứ phải cùng một gói. Kho dữ liệu (SupportTicketContextRepository) là mock.
 */
class TicketRelatedContextTest {
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID BOOKING = UUID.randomUUID(), MEMBERSHIP = UUID.randomUUID(), PAYMENT = UUID.randomUUID();
    private static final UUID PLAN_3M = UUID.randomUUID(), PLAN_6M = UUID.randomUUID();
    private static final String NOT_OWNED = "Thông tin liên quan không tồn tại hoặc không thuộc tài khoản của bạn.";

    private final SupportTicketContextRepository repository = mock(SupportTicketContextRepository.class);
    private final SupportTicketRelatedContextService service = new SupportTicketRelatedContextService(repository);

    {
        // Kho thật trả null khi không tìm thấy (Mockito mặc định trả Map rỗng nên phải đặt rõ).
        when(repository.find(any(), any(), any())).thenReturn(null);
    }

    private static Create create(UUID booking, UUID membership, UUID payment) {
        return new Create("Tiêu đề", "MEMBERSHIP", "Nội dung", booking, membership, payment);
    }

    private void owns(String type, UUID id, UUID plan) {
        var item = new HashMap<String, Object>(); item.put("id", id); item.put("plan_id", plan);
        when(repository.find(type, OWNER, id)).thenReturn(item);
    }

    private static void rejected(String message, Runnable call) {
        var error = assertThrows(BusinessException.class, call::run);
        assertEquals(400, error.status());
        assertEquals(message, error.getMessage());
    }

    @Test @DisplayName("UTCID01: Không gắn thông tin liên quan nào -> hợp lệ, không cần tra cứu")
    void utcid01_nothingAttached() {
        assertDoesNotThrow(() -> service.validate(OWNER, create(null, null, null)));
        verifyNoInteractions(repository);
    }

    @Test @DisplayName("UTCID02: Gia sư gắn gói hội viên và giao dịch của mình, cùng gói 3 tháng -> hợp lệ")
    void utcid02_ownMembershipAndPaymentSamePlan() {
        owns("membership", MEMBERSHIP, PLAN_3M);
        owns("payment", PAYMENT, PLAN_3M);
        assertDoesNotThrow(() -> service.validate(OWNER, create(null, MEMBERSHIP, PAYMENT)));
    }

    @Test @DisplayName("UTCID03: Gắn buổi học thử không thuộc mình -> 400 'Thông tin liên quan không tồn tại hoặc không thuộc tài khoản của bạn.'")
    void utcid03_bookingNotOwned() {
        rejected(NOT_OWNED, () -> service.validate(OWNER, create(BOOKING, null, null)));
    }

    @Test @DisplayName("UTCID04: Gắn gói hội viên của gia sư khác (hoặc học viên gắn gói hội viên) -> 400")
    void utcid04_membershipNotOwned() {
        rejected(NOT_OWNED, () -> service.validate(OWNER, create(null, MEMBERSHIP, null)));
    }

    @Test @DisplayName("UTCID05: Gắn giao dịch không thuộc mình -> 400")
    void utcid05_paymentNotOwned() {
        owns("membership", MEMBERSHIP, PLAN_3M);
        rejected(NOT_OWNED, () -> service.validate(OWNER, create(null, MEMBERSHIP, PAYMENT)));
    }

    @Test @DisplayName("UTCID06: Gói hội viên 3 tháng nhưng giao dịch của gói 6 tháng -> 400 'Gói hội viên và giao dịch được chọn không khớp nhau.'")
    void utcid06_planMismatch() {
        owns("membership", MEMBERSHIP, PLAN_3M);
        owns("payment", PAYMENT, PLAN_6M);
        rejected("Gói hội viên và giao dịch được chọn không khớp nhau.", () -> service.validate(OWNER, create(null, MEMBERSHIP, PAYMENT)));
    }

    // ---------- Danh sách để gắn và hiển thị thông tin đã gắn (candidates, detail) ----------

    private static final UUID TICKET = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    private static Map<String, Object> ticket(UUID booking, UUID payment) {
        var t = new HashMap<String, Object>();
        t.put("ticket_id", TICKET); t.put("user_id", OWNER); t.put("related_booking_id", booking); t.put("related_transaction_id", payment);
        return t;
    }

    @Test @DisplayName("UTCID07: Học viên mở danh sách buổi học thử để gắn -> nhãn 'Lịch học thử {ngày giờ} · Đã xác nhận', có tổng số")
    void utcid07_bookingCandidates() {
        when(repository.list("booking", OWNER, 0, 20)).thenReturn(List.of(Map.of("id", BOOKING, "label", "25/11/2026 19:00", "state", "CONFIRMED")));
        when(repository.count("booking", OWNER)).thenReturn(1L);
        var page = service.candidates("booking", OWNER, 0, 20);
        @SuppressWarnings("unchecked") var item = ((List<Map<String, Object>>) page.get("items")).get(0);
        assertEquals("Lịch học thử 25/11/2026 19:00 · Đã xác nhận", item.get("label"));
        assertEquals(1L, page.get("totalElements"));
    }

    @Test @DisplayName("UTCID08: Yêu cầu gắn buổi học và giao dịch còn tồn tại -> hiện cả hai kèm trạng thái, mở được")
    void utcid08_detailAvailable() {
        when(repository.originalLinks(TICKET)).thenReturn(Map.of());
        when(repository.find("booking", OWNER, BOOKING)).thenReturn(Map.of("id", BOOKING, "label", "25/11/2026 19:00", "state", "COMPLETED"));
        when(repository.find("payment", OWNER, PAYMENT)).thenReturn(Map.of("id", PAYMENT, "label", "Gói 3 tháng", "state", "SUCCESS"));
        var items = service.detail(ticket(BOOKING, PAYMENT));
        assertEquals(2, items.size());
        assertEquals("Thanh toán gói Gói 3 tháng · Thành công", items.get(1).get("label"));
        assertEquals(true, items.get(0).get("available"));
    }

    @Test @DisplayName("UTCID09: Thông tin đã gắn nay không còn -> hiện 'Thông tin liên quan không còn được cung cấp'")
    void utcid09_detailRemoved() {
        when(repository.originalLinks(TICKET)).thenReturn(Map.of());
        var item = service.detail(ticket(BOOKING, null)).get(0);
        assertEquals(false, item.get("available"));
        assertEquals("Thông tin liên quan không còn được cung cấp", item.get("label"));
    }

    @Test @DisplayName("UTCID10: Yêu cầu cũ chưa lưu liên kết -> lấy liên kết từ lịch sử lúc tạo")
    void utcid10_detailFromOriginalLinks() {
        when(repository.originalLinks(TICKET)).thenReturn(Map.of("related_booking_id", BOOKING));
        when(repository.find("booking", OWNER, BOOKING)).thenReturn(Map.of("id", BOOKING, "label", "25/11/2026 19:00", "state", "CANCELLED"));
        assertEquals("Lịch học thử 25/11/2026 19:00 · Đã hủy", service.detail(ticket(null, null)).get(0).get("label"));
    }
}
