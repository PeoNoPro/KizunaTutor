package com.kizuna.features.user_management;

import com.kizuna.features.user_management.service.UserStatusMailService;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.util.HtmlUtils;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của UserStatusMailService (email khi Manager đổi trạng thái tài khoản). */
class UserStatusMailServiceUnitTest {


    JavaMailSender sender;
    UserStatusMailService service;

    @BeforeEach
    void setUp() {
        sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        service = new UserStatusMailService(sender, "kizunatutor@gmail.com");
    }

    MimeMessage sent() {
        ArgumentCaptor<MimeMessage> c = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender, timeout(3000)).send(c.capture());
        return c.getValue();
    }

    static String body(MimeMessage m) throws Exception {
        Multipart outer = (Multipart) m.getContent();
        Multipart inner = (Multipart) outer.getBodyPart(0).getContent();
        return HtmlUtils.htmlUnescape((String) inner.getBodyPart(0).getContent());
    }

    @Nested
    class StatusChangedAfterCommit {

        @Test
        void suspended() throws Exception {
            service.statusChangedAfterCommit("a@example.com", "Nguyễn Văn A", "SUSPENDED", "Liên hệ hỗ trợ");
            MimeMessage m = sent();
            assertEquals("a@example.com", m.getAllRecipients()[0].toString());
            assertEquals("Tài khoản KizunaTutor của bạn đã bị tạm khóa", m.getSubject());
            assertTrue(body(m).contains("Liên hệ hỗ trợ"));
        }

        @Test
        void banned() throws Exception {
            service.statusChangedAfterCommit("a@example.com", "A", "BANNED", null);
            assertEquals("Tài khoản KizunaTutor của bạn đã bị khóa vĩnh viễn", sent().getSubject());
        }

        @Test
        void reopened() throws Exception {
            service.statusChangedAfterCommit("a@example.com", "A", "ACTIVE", null);
            MimeMessage m = sent();
            assertEquals("Tài khoản KizunaTutor của bạn đã được mở lại", m.getSubject());
            assertFalse(body(m).contains("Lời nhắn từ Quản lý vận hành"));
        }

        @Test
        void escaping() throws Exception {
            service.statusChangedAfterCommit("a@example.com", " ", "SUSPENDED", "<b>x</b>");
            MimeMessage m = sent();
            String raw = (String) ((Multipart) ((Multipart) m.getContent()).getBodyPart(0).getContent()).getBodyPart(0).getContent();
            assertTrue(body(m).contains("Xin chào bạn"));
            assertFalse(raw.contains("<b>x</b>"));
        }

        @Test
        void noEmail() {
            service.statusChangedAfterCommit("  ", "A", "SUSPENDED", null);
            verify(sender, after(300).never()).send(any(MimeMessage.class));
        }

        @Test
        void smtpDown() {
            doThrow(new MailSendException("SMTP down")).when(sender).send(any(MimeMessage.class));
            assertDoesNotThrow(() -> service.statusChangedAfterCommit("a@example.com", "A", "BANNED", null));
            verify(sender, timeout(3000)).send(any(MimeMessage.class));
        }
    }
}
