package com.kizuna.features.notification.service;

import com.kizuna.features.notification.repository.NotificationDispatchRepository;
import com.kizuna.features.notification.repository.NotificationDispatchRepository.Claimed;
import com.kizuna.features.notification.repository.NotificationDispatchRepository.EmailTarget;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-12: Gửi email thông báo ở tác vụ nền - NotificationDispatchWorker.deliver(Claimed). (UC-120 bước 4, AF-3, AF-4; spec 012 FR-006, FR-011)
 * Tôn trọng tùy chọn và trạng thái tài khoản lúc gửi; chắc chắn chưa gửi thì thử lại tối đa 4 lần; không rõ đã gửi hay chưa
 * (hết thời gian chờ) thì không gửi lại để tránh trùng; máy chủ thư từ chối địa chỉ thì thất bại.
 */
class NotificationDispatchWorkerTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-09T03:00:00Z"), ZoneOffset.UTC);
    private final NotificationDispatchRepository dispatches = mock(NotificationDispatchRepository.class);
    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final NotificationDispatchWorker worker = new NotificationDispatchWorker(dispatches, mail, mock(PlatformTransactionManager.class), CLOCK);
    private final UUID delivery = UUID.randomUUID(), dispatch = UUID.randomUUID(), user = UUID.randomUUID();

    private void target(boolean active, boolean emailOn, String email) {
        when(dispatches.emailTarget(dispatch, user)).thenReturn(Optional.of(new EmailTarget(email, active, emailOn, "Bảo trì\nhệ thống", "Hệ thống bảo trì lúc 22 giờ.")));
    }

    private void target() { target(true, true, "learner@test.invalid"); }

    private void deliver(int attempt) { worker.deliver(new Claimed(delivery, dispatch, user, attempt)); }

    private void mailFails(RuntimeException error) { doThrow(error).when(mail).send(any(SimpleMailMessage.class)); }

    private void notSent() { verify(mail, never()).send(any(SimpleMailMessage.class)); }

    // ---------- Thành công (N) ----------

    @Test @DisplayName("UTCID01: Tài khoản hoạt động, đã bật email -> gửi thư có người gửi KizunaTutor, tiêu đề một dòng có tiền tố [KizunaTutor], ghi 'email được nhận gửi'")
    void utcid01_accepted() {
        worker.senderEmail = "kizunatutor@test.invalid";
        target();
        deliver(1);
        var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        assertEquals("KizunaTutor <kizunatutor@test.invalid>", sent.getValue().getFrom());
        assertArrayEquals(new String[]{"learner@test.invalid"}, sent.getValue().getTo());
        assertEquals("[KizunaTutor] Bảo trì hệ thống", sent.getValue().getSubject());
        verify(dispatches).finish(delivery, "EMAIL_ACCEPTED", null, null);
    }

    // ---------- Biên (B) ----------

    @Test @DisplayName("UTCID02: Lần thử 3 không kết nối được máy chủ thư (dưới mức tối đa) -> hẹn thử lại")
    void utcid02_retryBeforeLimit() {
        target();
        mailFails(new MailSendException("x", new ConnectException("refused")));
        deliver(3);
        verify(dispatches).finish(eq(delivery), eq("PENDING"), eq("RETRY"), any(OffsetDateTime.class));
    }

    @Test @DisplayName("UTCID03: Lần thử thứ 4 vẫn không kết nối được (đạt mức tối đa) -> thất bại, không thử nữa")
    void utcid03_failAtLimit() {
        target();
        mailFails(new MailSendException("x", new ConnectException("refused")));
        deliver(4);
        verify(dispatches).finish(delivery, "FAILED", "UNAVAILABLE", null);
    }

    // ---------- Bất thường (A) ----------

    @Test @DisplayName("UTCID04: Người nhận đã tắt email ở nhóm này -> bỏ qua theo tùy chọn, không gửi")
    void utcid04_emailTurnedOff() {
        target(true, false, "learner@test.invalid");
        deliver(1);
        verify(dispatches).finish(delivery, "SKIPPED", "PREFERENCE", null);
        notSent();
    }

    @Test @DisplayName("UTCID05: Tài khoản đã bị khóa -> bỏ qua, không gửi")
    void utcid05_inactiveAccount() {
        target(false, true, "learner@test.invalid");
        deliver(1);
        verify(dispatches).finish(delivery, "SKIPPED", "INACTIVE", null);
        notSent();
    }

    @Test @DisplayName("UTCID06: Tài khoản không có email -> bỏ qua, không gửi")
    void utcid06_noEmail() {
        target(true, true, " ");
        deliver(1);
        verify(dispatches).finish(delivery, "SKIPPED", "NO_EMAIL", null);
        notSent();
    }

    @Test @DisplayName("UTCID07: Lần thử 1 không kết nối được máy chủ thư -> hẹn thử lại sau 30 giây")
    void utcid07_connectionRefused() {
        target();
        mailFails(new MailSendException("x", new ConnectException("refused")));
        deliver(1);
        verify(dispatches).finish(delivery, "PENDING", "RETRY", OffsetDateTime.now(CLOCK).plusSeconds(30));
    }

    @Test @DisplayName("UTCID08: Sai tài khoản đăng nhập máy chủ thư -> chắc chắn chưa gửi, hẹn thử lại")
    void utcid08_authenticationError() {
        target();
        mailFails(new MailAuthenticationException("auth"));
        deliver(1);
        verify(dispatches).finish(eq(delivery), eq("PENDING"), eq("RETRY"), any(OffsetDateTime.class));
    }

    @Test @DisplayName("UTCID09: Hết thời gian chờ (không rõ đã gửi chưa) -> ghi 'chưa xác định', không gửi lại")
    void utcid09_timeout() {
        target();
        mailFails(new MailSendException("x", new SocketTimeoutException("slow")));
        deliver(1);
        verify(dispatches).finish(delivery, "UNKNOWN", "TIMEOUT", null);
        verify(dispatches, never()).finish(eq(delivery), eq("PENDING"), any(), any());
    }

    @Test @DisplayName("UTCID10: Máy chủ thư từ chối địa chỉ nhận -> thất bại, không thử lại")
    void utcid10_addressRejected() {
        target();
        mailFails(new MailSendException("x", new jakarta.mail.SendFailedException("bad address")));
        deliver(1);
        verify(dispatches).finish(delivery, "FAILED", "REJECTED", null);
    }
}
