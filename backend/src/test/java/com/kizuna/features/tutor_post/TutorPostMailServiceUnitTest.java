package com.kizuna.features.tutor_post;

import com.kizuna.features.tutor_post.service.TutorPostMailService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test theo từng hàm của TutorPostMailService (email kết quả duyệt bài đăng). */
class TutorPostMailServiceUnitTest {


    JavaMailSender sender;
    TutorPostMailService service;

    @BeforeEach
    void setUp() {
        sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        service = new TutorPostMailService(sender, "kizunatutor@gmail.com");
    }

    MimeMessage sent() {
        ArgumentCaptor<MimeMessage> c = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender, timeout(3000)).send(c.capture());
        return c.getValue();
    }

    static String raw(MimeMessage m) throws Exception {
        m.saveChanges();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        m.writeTo(out);
        return out.toString(StandardCharsets.UTF_8);
    }

    static String body(MimeMessage m) throws Exception {
        jakarta.mail.Multipart mp = (jakarta.mail.Multipart) m.getContent();
        jakarta.mail.Multipart inner = (jakarta.mail.Multipart) mp.getBodyPart(0).getContent();
        return org.springframework.web.util.HtmlUtils.htmlUnescape((String) inner.getBodyPart(0).getContent());
    }

    void nothingSent() {
        verify(sender, after(300).never()).send(any(MimeMessage.class));
    }

    @Nested
    class ApprovedAfterCommit {

        @Test
        void sendsEmail() throws Exception {
            service.approvedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3");
            MimeMessage m = sent();
            assertEquals("gs@kizuna.test", m.getAllRecipients()[0].toString());
            assertEquals("Bài đăng của bạn đã được duyệt", m.getSubject());
        }

        @Test
        void bodyMentionsPost() throws Exception {
            service.approvedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3");
            String b = body(sent());
            assertTrue(b.contains("Bài N3"));
            assertTrue(b.contains("Tìm gia sư"));
        }

        @Test
        void noName() throws Exception {
            service.approvedAfterCommit("gs@kizuna.test", null, "Bài N3");
            assertTrue(body(sent()).contains("Xin chào bạn"));
        }

        @Test
        void blankEmail() {
            service.approvedAfterCommit("  ", "Gia sư A", "Bài N3");
            nothingSent();
        }

        @Test
        void smtpDown() {
            doThrow(new MailSendException("SMTP down")).when(sender).send(any(MimeMessage.class));
            assertDoesNotThrow(() -> service.approvedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3"));
            verify(sender, timeout(3000)).send(any(MimeMessage.class));
        }
    }

    @Nested
    class RejectedAfterCommit {

        @Test
        void sendsReason() throws Exception {
            service.rejectedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3", "Thiếu lộ trình");
            MimeMessage m = sent();
            assertEquals("Bài đăng của bạn không được duyệt", m.getSubject());
            assertTrue(body(m).contains("Thiếu lộ trình"));
        }

        @Test
        void resubmitTime() throws Exception {
            service.rejectedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3", "Thiếu lộ trình",
                    OffsetDateTime.of(2026, 12, 16, 3, 0, 0, 0, ZoneOffset.UTC));
            assertTrue(body(sent()).contains("10:00 ngày 16/12/2026"));
        }

        @Test
        void updateRejected() throws Exception {
            service.rejectedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3", "Sai giá", null);
            assertTrue(body(sent()).contains("gửi bản cập nhật khác ngay"));
        }

        @Test
        void escapesHtml() throws Exception {
            service.rejectedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài <N3>", "Thiếu <lộ trình>");
            assertFalse(raw(sent()).contains("<lộ trình>"));
        }

        @Test
        void noEmail() {
            service.rejectedAfterCommit(null, "Gia sư A", "Bài N3", "Lý do");
            nothingSent();
        }
    }

    @Nested
    class RevisionRequestedAfterCommit {

        @Test
        void sends() throws Exception {
            service.revisionRequestedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3", "Bổ sung lộ trình");
            MimeMessage m = sent();
            assertEquals("Vui lòng bổ sung bài đăng", m.getSubject());
            assertTrue(body(m).contains("Bổ sung lộ trình"));
        }

        @Test
        void lineBreaks() throws Exception {
            service.revisionRequestedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3", "Dòng 1\nDòng 2");
            assertTrue(body(sent()).contains("Dòng 1<br>Dòng 2"));
        }

        @Test
        void nullMessage() throws Exception {
            service.revisionRequestedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3", null);
            assertEquals("Vui lòng bổ sung bài đăng", sent().getSubject());
        }

        @Test
        void blankEmail() {
            service.revisionRequestedAfterCommit("", "Gia sư A", "Bài N3", "Bổ sung");
            nothingSent();
        }

        @Test
        void smtpDown() {
            doThrow(new MailSendException("SMTP down")).when(sender).send(any(MimeMessage.class));
            assertDoesNotThrow(() -> service.revisionRequestedAfterCommit("gs@kizuna.test", "Gia sư A", "Bài N3", "Bổ sung"));
            verify(sender, timeout(3000)).send(any(MimeMessage.class));
        }
    }
}
