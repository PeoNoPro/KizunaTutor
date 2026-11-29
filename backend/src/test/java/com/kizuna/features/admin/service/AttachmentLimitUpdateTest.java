package com.kizuna.features.admin.service;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.admin.dto.OperationsActor;
import com.kizuna.features.admin.service.SystemSettingService.AttachmentLimitUpdate;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.time.*;
import java.util.*;

import static com.kizuna.features.admin.service.SystemSettingService.ATTACHMENT_KEY;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-11: Admin đổi giới hạn tệp đính kèm hỗ trợ - SystemSettingService.updateAttachmentLimit(AttachmentLimitUpdate).
 * Giới hạn 1–10 MB, bắt buộc lý do (tối đa 2000 ký tự), giá trị mới phải khác giá trị đang dùng, so phiên bản để không ghi đè.
 * Phần kiểm tra dữ liệu nhập nằm ở DTO (@Valid ở controller) nên kiểm bằng Validator như khi chạy thật.
 * Đọc/ghi bảng cấu hình (value, version, save) được giả lập để không chạm DB thật.
 */
class AttachmentLimitUpdateTest {
    private static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private final EntityManager em = mock(EntityManager.class, RETURNS_DEEP_STUBS);
    private final OperationsActorResolver actors = mock(OperationsActorResolver.class);
    private final OperationsCommandExecutor locks = mock(OperationsCommandExecutor.class);
    private final SystemSettingService service = spy(new SystemSettingService(em, actors, locks,
            Clock.fixed(Instant.parse("2026-11-20T03:00:00Z"), ZoneOffset.UTC)));

    @BeforeEach
    void setUp() {
        when(actors.requireAdmin()).thenReturn(new OperationsActor(ADMIN, "ROLE_ADMIN", "Quản trị viên", "admin@test.invalid", false));
        doReturn(2L).when(service).version(ATTACHMENT_KEY);
        doNothing().when(service).save(any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    /** Giá trị đang lưu trong bảng cấu hình trước khi đổi, và sau khi đổi (đọc lại để trả kết quả). */
    private void stored(String before, String after) {
        doReturn(Optional.ofNullable(before), Optional.ofNullable(after)).when(service).value(ATTACHMENT_KEY);
    }

    private static AttachmentLimitUpdate update(Integer mb, Long version, String reason) { return new AttachmentLimitUpdate(mb, version, reason); }

    private static Set<String> errors(AttachmentLimitUpdate r) {
        var set = new HashSet<String>();
        validator.validate(r).forEach(v -> set.add(v.getMessage()));
        return set;
    }

    private static BusinessException fails(int status, Executable call) {
        var error = assertThrows(BusinessException.class, call);
        assertEquals(status, error.status(), error.getMessage());
        return error;
    }

    private void verifySaved(String before, String after, String reason) {
        verify(service).save(eq(ATTACHMENT_KEY), eq("NUMBER"), any(), eq(before), eq(after), eq(ADMIN), eq(reason), eq(ATTACHMENT_KEY), eq(before), eq(after));
    }

    private void nothingSaved() { verify(service, never()).save(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()); }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Change from 10 MB to 5 MB, correct version, reason given -> value and history saved, new limit returned")
    void utcid01_lowerLimit() {
        stored("10", "5");

        var result = service.updateAttachmentLimit(update(5, 2L, "Giảm dung lượng lưu trữ."));

        verify(locks).lockAdmin(ADMIN);
        verifySaved("10", "5", "Giảm dung lượng lưu trữ.");
        assertEquals(5, result.get("maxMegabytes"));
        assertEquals(10, result.get("ceilingMegabytes"));
    }

    @Test @DisplayName("UTCID02: Never configured (default 10 MB), change to 3 MB -> saved, history records old value 10")
    void utcid02_firstChange() {
        stored(null, "3");
        service.updateAttachmentLimit(update(3, 2L, "Thiết lập lần đầu."));
        verifySaved("10", "3", "Thiết lập lần đầu.");
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID03: Limit 1 MB (lower boundary) -> valid, saved")
    void utcid03_oneMegabyte() {
        assertTrue(errors(update(1, 2L, "Lý do")).isEmpty());
        stored("10", "1");
        service.updateAttachmentLimit(update(1, 2L, "Lý do"));
        verifySaved("10", "1", "Lý do");
    }

    @Test @DisplayName("UTCID04: Limit 10 MB (upper boundary), currently 5 MB -> valid, saved")
    void utcid04_tenMegabytes() {
        assertTrue(errors(update(10, 2L, "Lý do")).isEmpty());
        stored("5", "10");
        service.updateAttachmentLimit(update(10, 2L, "Lý do"));
        verifySaved("5", "10", "Lý do");
    }

    @Test @DisplayName("UTCID05: Limit 0 MB (below boundary) -> 'Giới hạn tối thiểu là 1 MB.'")
    void utcid05_zero() {
        assertEquals(Set.of("Giới hạn tối thiểu là 1 MB."), errors(update(0, 2L, "Lý do")));
    }

    @Test @DisplayName("UTCID06: Limit 11 MB (over boundary) -> 'Giới hạn tối đa là 10 MB.'")
    void utcid06_eleven() {
        assertEquals(Set.of("Giới hạn tối đa là 10 MB."), errors(update(11, 2L, "Lý do")));
    }

    @Test @DisplayName("UTCID07: Reason exactly 2000 characters (upper boundary) -> valid")
    void utcid07_reason2000() {
        assertTrue(errors(update(5, 2L, "a".repeat(2000))).isEmpty());
    }

    @Test @DisplayName("UTCID08: Reason 2001 characters (over boundary) -> 'Lý do tối đa 2000 ký tự.'")
    void utcid08_reason2001() {
        assertEquals(Set.of("Lý do tối đa 2000 ký tự."), errors(update(5, 2L, "a".repeat(2001))));
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID09: Limit not entered -> 'Vui lòng nhập giới hạn.'")
    void utcid09_missingLimit() {
        assertEquals(Set.of("Vui lòng nhập giới hạn."), errors(update(null, 2L, "Lý do")));
    }

    @Test @DisplayName("UTCID10: Reason contains only spaces -> 'Vui lòng nhập lý do.'")
    void utcid10_blankReason() {
        assertEquals(Set.of("Vui lòng nhập lý do."), errors(update(5, 2L, "   ")));
    }

    @Test @DisplayName("UTCID11: Version not sent -> 'Vui lòng tải lại dữ liệu.'")
    void utcid11_missingVersion() {
        assertEquals(Set.of("Vui lòng tải lại dữ liệu."), errors(update(5, null, "Lý do")));
    }

    @Test @DisplayName("UTCID12: New value equals the current value -> 400 'Giá trị mới trùng với giá trị hiện hành.'")
    void utcid12_sameValue() {
        stored("5", "5");
        assertEquals("Giá trị mới trùng với giá trị hiện hành.", fails(400, () -> service.updateAttachmentLimit(update(5, 2L, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID13: Another Admin just saved (stale version) -> 409 'Cấu hình đã được người khác thay đổi…'")
    void utcid13_staleVersion() {
        stored("10", "5");
        assertEquals("Cấu hình đã được người khác thay đổi. Vui lòng tải lại trước khi lưu.",
                fails(409, () -> service.updateAttachmentLimit(update(5, 1L, "Lý do"))).getMessage());
        nothingSaved();
    }

    @Test @DisplayName("UTCID14: Caller is not Admin -> 403")
    void utcid14_notAdmin() {
        when(actors.requireAdmin()).thenThrow(new BusinessException(403, "Bạn không có quyền sử dụng chức năng này."));
        assertEquals("Bạn không có quyền sử dụng chức năng này.", fails(403, () -> service.updateAttachmentLimit(update(5, 2L, "Lý do"))).getMessage());
        verifyNoInteractions(locks);
        nothingSaved();
    }
}
