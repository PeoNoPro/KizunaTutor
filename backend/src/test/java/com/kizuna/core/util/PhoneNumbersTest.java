package com.kizuna.core.util;

import com.kizuna.core.exception.ConflictException;
import com.kizuna.core.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.*;

/** Quy tắc chung chặn trùng số điện thoại giữa các tài khoản. */
class PhoneNumbersTest {

    private final UserRepository users = mock(UserRepository.class);

    @Test
    @DisplayName("Chuẩn hóa: bỏ ký tự không phải số; 84 + 9 số → 0 + 9 số; rỗng → null")
    void normalize() {
        assertEquals("0838445533", PhoneNumbers.normalize("0838445533"));
        assertEquals("0838445533", PhoneNumbers.normalize("+84 838 445 533"));
        assertEquals("0838445533", PhoneNumbers.normalize("84838445533"));
        assertEquals("0838445533", PhoneNumbers.normalize("0838.445.533"));
        assertNull(PhoneNumbers.normalize("   "));
        assertNull(PhoneNumbers.normalize(null));
    }

    @Test
    @DisplayName("Hỏi repository theo số đã chuẩn hóa, loại trừ chính tài khoản đang sửa")
    void checksNormalizedPhoneExcludingSelf() {
        UUID me = UUID.randomUUID();
        when(users.existsOtherActiveUserWithPhone("0838445533", me)).thenReturn(true);
        assertTrue(PhoneNumbers.isUsedByOther(users, "+84 838 445 533", me));
        ConflictException ex = assertThrows(ConflictException.class,
                () -> PhoneNumbers.requireNotUsedByOther(users, "0838445533", me));
        assertEquals(PhoneNumbers.TAKEN_MESSAGE, ex.getMessage());
    }

    @Test
    @DisplayName("Số trống không cần kiểm tra; tài khoản mới (userId null) vẫn kiểm tra được")
    void blankPhoneSkipsAndNewAccountWorks() {
        assertFalse(PhoneNumbers.isUsedByOther(users, "", UUID.randomUUID()));
        verify(users, never()).existsOtherActiveUserWithPhone(anyString(), any());

        when(users.existsOtherActiveUserWithPhone(eq("0912345678"), notNull())).thenReturn(true);
        assertTrue(PhoneNumbers.isUsedByOther(users, "0912345678", null));
    }
}
