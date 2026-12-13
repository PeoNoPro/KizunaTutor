package com.kizuna.features.verification;

import com.kizuna.features.verification.service.VerificationNotificationService;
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

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của VerificationNotificationService (email kết quả xét duyệt hồ sơ gia sư). */
class VerificationNotificationServiceUnitTest {


    JavaMailSender sender;
    VerificationNotificationService service;

    @BeforeEach
    void setUp() {
        sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        service = new VerificationNotificationService(sender, "kizunatutor@gmail.com");
    }

    MimeMessage sent() {
        ArgumentCaptor<MimeMessage> c = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender, timeout(3000)).send(c.capture());
        return c.getValue();
    }

    static String body(MimeMessage m) throws Exception {
        Multipart inner = (Multipart) ((Multipart) m.getContent()).getBodyPart(0).getContent();
        return HtmlUtils.htmlUnescape((String) inner.getBodyPart(0).getContent());
    }

    void nothingSent() {
        verify(sender, after(300).never()).send(any(MimeMessage.class));
    }

    @Nested
    class ApprovedAfterCommit {

        @Test
        void sends() throws Exception {
            service.approvedAfterCommit("gs@kizuna.test", "Gia sư B");
            MimeMessage m = sent();
            assertEquals("gs@kizuna.test", m.getAllRecipients()[0].toString());
            assertEquals("Hồ sơ gia sư của bạn đã được phê duyệt", m.getSubject());
        }

        @Test
        void body() throws Exception {
            service.approvedAfterCommit("gs@kizuna.test", "Gia sư B");
            String b = VerificationNotificationServiceUnitTest.body(sent());
            assertTrue(b.contains("Gia sư B") && b.contains("đã được cán bộ học vụ phê duyệt"));
        }

        @Test
        void escapes() throws Exception {
            service.approvedAfterCommit("gs@kizuna.test", "<b>B</b>");
            String raw = (String) ((Multipart) ((Multipart) sent().getContent()).getBodyPart(0).getContent()).getBodyPart(0).getContent();
            assertFalse(raw.contains("<b>B</b>"));
        }

        @Test
        void noEmail() {
            service.approvedAfterCommit(null, "Gia sư B");
            nothingSent();
        }

        @Test
        void smtpDown() {
            doThrow(new MailSendException("SMTP down")).when(sender).send(any(MimeMessage.class));
            assertDoesNotThrow(() -> service.approvedAfterCommit("gs@kizuna.test", "Gia sư B"));
            verify(sender, timeout(3000)).send(any(MimeMessage.class));
        }
    }

    @Nested
    class RejectedAfterCommit {

        @Test
        void sends() throws Exception {
            service.rejectedAfterCommit("gs@kizuna.test", "Gia sư B", "Thông tin không trùng khớp với giấy tờ", "Sai họ tên");
            MimeMessage m = sent();
            assertEquals("Kết quả xét duyệt hồ sơ gia sư của bạn", m.getSubject());
            String b = body(m);
            assertTrue(b.contains("Thông tin không trùng khớp với giấy tờ") && b.contains("Sai họ tên"));
        }

        @Test
        void resubmitTime() throws Exception {
            service.rejectedAfterCommit("gs@kizuna.test", "Gia sư B", "Khác", null, OffsetDateTime.of(2026, 12, 16, 3, 0, 0, 0, ZoneOffset.UTC));
            assertTrue(body(sent()).contains("10:00 ngày 16/12/2026"));
        }

        @Test
        void defaults() throws Exception {
            service.rejectedAfterCommit("gs@kizuna.test", "Gia sư B", "Khác", "  ");
            String b = body(sent());
            assertFalse(b.contains("Nhận xét của cán bộ học vụ"));
            assertTrue(b.contains("sau 3 ngày kể từ hôm nay"));
        }

        @Test
        void noEmail() {
            service.rejectedAfterCommit("", "Gia sư B", "Khác", "x");
            nothingSent();
        }

        @Test
        void smtpDown() {
            doThrow(new MailSendException("SMTP down")).when(sender).send(any(MimeMessage.class));
            assertDoesNotThrow(() -> service.rejectedAfterCommit("gs@kizuna.test", "Gia sư B", "Khác", "x"));
            verify(sender, timeout(3000)).send(any(MimeMessage.class));
        }
    }

    @Nested
    class InfoRequestedAfterCommit {

        @Test
        void sends() throws Exception {
            service.infoRequestedAfterCommit("gs@kizuna.test", "Gia sư B", "Ảnh CCCD bị mờ");
            MimeMessage m = sent();
            assertEquals("Vui lòng bổ sung thông tin hồ sơ gia sư", m.getSubject());
            assertTrue(body(m).contains("Ảnh CCCD bị mờ"));
        }

        @Test
        void asksResubmit() throws Exception {
            service.infoRequestedAfterCommit("gs@kizuna.test", "Gia sư B", "Ảnh CCCD bị mờ");
            assertTrue(body(sent()).contains("cập nhật hồ sơ và nộp lại"));
        }

        @Test
        void lineBreak() throws Exception {
            service.infoRequestedAfterCommit("gs@kizuna.test", "Gia sư B", "Dòng 1\nDòng 2");
            assertTrue(body(sent()).contains("Dòng 1<br>Dòng 2"));
        }

        @Test
        void noEmail() {
            service.infoRequestedAfterCommit("  ", "Gia sư B", "x");
            nothingSent();
        }

        @Test
        void smtpDown() {
            doThrow(new MailSendException("SMTP down")).when(sender).send(any(MimeMessage.class));
            assertDoesNotThrow(() -> service.infoRequestedAfterCommit("gs@kizuna.test", "Gia sư B", "x"));
            verify(sender, timeout(3000)).send(any(MimeMessage.class));
        }
    }
}
