package com.kizuna.features.notification.unit;

import com.kizuna.features.notification.repository.NotificationDispatchRepository;
import com.kizuna.features.notification.repository.NotificationDispatchRepository.NewDispatch;
import com.kizuna.features.notification.service.NotificationEvents;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Tạo thông báo tự động khi có sự kiện nghiệp vụ - NotificationEvents.publish(...). (UC-120, spec 012 FR-015)
 * Mỗi sự kiện có mã riêng, xử lý lại không tạo thêm; người nhận do module nguồn chọn; đường dẫn chỉ là đường dẫn nội bộ;
 * tiêu đề một dòng tối đa 150 ký tự, nội dung tối đa 10.000 ký tự; lỗi lưu thông báo không làm hỏng thao tác nghiệp vụ.
 */
class NotificationEventPublishTest {
    private static final UUID LEARNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TUTOR = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final String KEY = "trial:00000000-0000-0000-0000-0000000000b1:accepted";
    private static final String PATH = "/learner/trial-bookings";

    private final NotificationDispatchRepository dispatches = mock(NotificationDispatchRepository.class);
    private final NotificationEvents events = new NotificationEvents(new NotificationEvents.Writer(dispatches,
            mock(javax.sql.DataSource.class), mock(org.springframework.transaction.PlatformTransactionManager.class)));
    private final AtomicReference<NewDispatch> inserted = new AtomicReference<>();

    {
        when(dispatches.insert(any())).thenAnswer(call -> { inserted.set(call.getArgument(0)); return true; });
    }

    private void publish(String title, String content, String path, List<UUID> recipients) {
        events.publish(KEY, "TRIAL", title, content, path, recipients);
    }

    private void nothingCreated() {
        verify(dispatches, never()).insert(any());
        verify(dispatches, never()).freeze(any(), any());
    }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Gia sư chấp nhận học thử -> tạo thông báo nhóm Học thử cho học viên, cả 2 kênh, kèm đường dẫn, chốt người nhận")
    void utcid01_newEvent() {
        publish("Gia sư đã nhận lịch học thử", "Buổi học thử lúc 19:00 ngày 25/11 đã được xác nhận.", PATH, List.of(LEARNER));
        var d = inserted.get();
        assertEquals("EVENT", d.origin()); assertEquals("EXPLICIT", d.targetMode()); assertEquals(KEY, d.eventKey());
        assertEquals("TRIAL", d.type()); assertEquals(List.of("IN_APP", "EMAIL"), d.channels()); assertEquals(PATH, d.actionPath());
        verify(dispatches).freeze(d.id(), List.of(LEARNER));
    }

    @Test @DisplayName("UTCID02: Danh sách người nhận có trùng và có ô trống -> mỗi người nhận đúng một bản")
    void utcid02_distinctRecipients() {
        publish("Tiêu đề", "Nội dung", null, Arrays.asList(LEARNER, null, TUTOR, LEARNER));
        verify(dispatches).freeze(inserted.get().id(), List.of(LEARNER, TUTOR));
    }

    @Test @DisplayName("UTCID03: Cùng sự kiện xử lý lại (mã đã có) -> không tạo thêm thông báo")
    void utcid03_sameEventAgain() {
        when(dispatches.insert(any())).thenReturn(false);
        publish("Tiêu đề", "Nội dung", PATH, List.of(LEARNER));
        verify(dispatches, never()).freeze(any(), any());
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID04: Tiêu đề có xuống dòng -> gộp thành một dòng")
    void utcid04_titleOneLine() {
        publish("Gia sư đã nhận\nlịch học thử", "Nội dung", PATH, List.of(LEARNER));
        assertEquals("Gia sư đã nhận lịch học thử", inserted.get().title());
    }

    @Test @DisplayName("UTCID05: Tiêu đề 151 ký tự (vượt biên) -> cắt còn 150 ký tự, kết thúc bằng dấu …")
    void utcid05_title151() {
        publish("a".repeat(151), "Nội dung", PATH, List.of(LEARNER));
        assertEquals("a".repeat(149) + "…", inserted.get().title());
    }

    @Test @DisplayName("UTCID06: Nội dung 10.001 ký tự (vượt biên) -> cắt còn 10.000 ký tự")
    void utcid06_content10001() {
        publish("Tiêu đề", "a".repeat(10_001), PATH, List.of(LEARNER));
        assertEquals(10_000, inserted.get().content().length());
    }

    @Test @DisplayName("UTCID07: Đường dẫn nội bộ đúng 300 ký tự (biên trên) -> chấp nhận")
    void utcid07_path300() {
        String path = "/" + "a".repeat(299);
        publish("Tiêu đề", "Nội dung", path, List.of(LEARNER));
        assertEquals(path, inserted.get().actionPath());
    }

    @Test @DisplayName("UTCID08: Đường dẫn 301 ký tự (vượt biên) -> từ chối, không tạo thông báo")
    void utcid08_path301() {
        assertThrows(IllegalArgumentException.class, () -> publish("Tiêu đề", "Nội dung", "/" + "a".repeat(300), List.of(LEARNER)));
        nothingCreated();
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID09: Không có người nhận -> bỏ qua, không tạo thông báo")
    void utcid09_noRecipients() {
        publish("Tiêu đề", "Nội dung", PATH, Collections.singletonList(null));
        nothingCreated();
    }

    @Test @DisplayName("UTCID10: Mã sự kiện trống -> bỏ qua, không tạo thông báo")
    void utcid10_blankKey() {
        events.publish("  ", "TRIAL", "Tiêu đề", "Nội dung", PATH, List.of(LEARNER));
        nothingCreated();
    }

    @Test @DisplayName("UTCID11: Nhóm thông báo không có trong danh mục ('CHAT') -> từ chối")
    void utcid11_unknownGroup() {
        assertThrows(IllegalArgumentException.class, () -> events.publish(KEY, "CHAT", "Tiêu đề", "Nội dung", PATH, List.of(LEARNER)));
        nothingCreated();
    }

    @Test @DisplayName("UTCID12: Đường dẫn ra trang ngoài ('https://evil.example') -> từ chối")
    void utcid12_externalLink() {
        assertThrows(IllegalArgumentException.class, () -> publish("Tiêu đề", "Nội dung", "https://evil.example", List.of(LEARNER)));
        nothingCreated();
    }

    @Test @DisplayName("UTCID13: Đường dẫn giả dạng nội bộ ('//evil.example', '/\\\\evil.example') -> từ chối")
    void utcid13_disguisedExternalLink() {
        assertThrows(IllegalArgumentException.class, () -> publish("Tiêu đề", "Nội dung", "//evil.example", List.of(LEARNER)));
        assertThrows(IllegalArgumentException.class, () -> publish("Tiêu đề", "Nội dung", "/\\evil.example", List.of(LEARNER)));
        nothingCreated();
    }

    @Test @DisplayName("UTCID14: Đường dẫn có xuống dòng hoặc khoảng trắng -> từ chối")
    void utcid14_pathWithBreak() {
        assertThrows(IllegalArgumentException.class, () -> publish("Tiêu đề", "Nội dung", "/a\nb", List.of(LEARNER)));
        nothingCreated();
    }

    @Test @DisplayName("UTCID15: Lưu thông báo bị lỗi cơ sở dữ liệu -> chỉ ghi log, thao tác nghiệp vụ vẫn thành công")
    void utcid15_storageError() {
        when(dispatches.insert(any())).thenThrow(new DataAccessResourceFailureException("db"));
        assertDoesNotThrow(() -> publish("Tiêu đề", "Nội dung", PATH, List.of(LEARNER)));
    }

    // ---------- Mặc định bật email cho Học thử / Kết nối gia sư (FR-006) ----------

    @Test @DisplayName("UTCID16: Sự kiện Học thử -> ghi mặc định bật email cho người nhận chưa thiết lập, TRƯỚC khi chốt người nhận")
    void utcid16_trialSavesEmailDefaultBeforeFreeze() {
        publish("Có yêu cầu học thử mới", "Nội dung", PATH, List.of(TUTOR));
        var order = inOrder(dispatches);
        order.verify(dispatches).saveEmailDefaults(List.of(TUTOR), "TRIAL");
        order.verify(dispatches).freeze(inserted.get().id(), List.of(TUTOR));
    }

    @Test @DisplayName("UTCID17: Sự kiện Kết nối gia sư -> cũng ghi mặc định bật email")
    void utcid17_connectionSavesEmailDefault() {
        events.publish("connection:x:created", "CONNECTION", "Có yêu cầu kết nối mới", "Nội dung", PATH, List.of(TUTOR));
        verify(dispatches).saveEmailDefaults(List.of(TUTOR), "CONNECTION");
    }

    @Test @DisplayName("UTCID18: Nhóm khác (Thanh toán) -> không ghi mặc định, email vẫn tắt nếu chưa thiết lập")
    void utcid18_otherTypeKeepsEmailOff() {
        events.publish("payment:x:success", "PAYMENT", "Thanh toán thành công", "Nội dung", PATH, List.of(TUTOR));
        verify(dispatches, never()).saveEmailDefaults(any(), any());
    }

    @Test @DisplayName("UTCID19: Sự kiện đã xử lý (trùng mã) -> không ghi gì thêm")
    void utcid19_duplicateWritesNothing() {
        when(dispatches.insert(any())).thenReturn(false);
        publish("Tiêu đề", "Nội dung", PATH, List.of(TUTOR));
        verify(dispatches, never()).saveEmailDefaults(any(), any());
    }
}
