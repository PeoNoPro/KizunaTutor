package com.kizuna.features.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.features.notification.service.NotificationEvents;
import com.kizuna.features.payment.service.MembershipExpiryService;
import com.kizuna.features.payment.service.MembershipPeriodCalculator;
import com.kizuna.features.payment.service.MembershipReminderScheduler;
import com.kizuna.features.payment.service.PaymentLogWriter;
import com.kizuna.features.payment.service.PaymentNotificationService;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.util.HtmlUtils;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Report 5.1 – Unit test các hàm hỗ trợ của gói hội viên: tính thời hạn, nhật ký thanh toán, email kích hoạt, nhắc hết hạn. */
class MembershipHelpersUnitTest {


    @Nested
    class Calculate {

        final MembershipPeriodCalculator calc = new MembershipPeriodCalculator();
        final LocalDate today = LocalDate.of(2026, 11, 4);

        @Test
        void fresh() {
            assertEquals(new MembershipPeriodCalculator.Period(today, LocalDate.of(2026, 12, 3)), calc.calculate(today, null, 1));
        }

        @Test
        void stacked() {
            assertEquals(new MembershipPeriodCalculator.Period(LocalDate.of(2026, 11, 21), LocalDate.of(2027, 2, 20)),
                    calc.calculate(today, LocalDate.of(2026, 11, 20), 3));
        }

        @Test
        void endsToday() {
            assertEquals(LocalDate.of(2026, 11, 5), calc.calculate(today, today, 1).startDate());
        }

        @Test
        void endedYesterday() {
            assertEquals(today, calc.calculate(today, today.minusDays(1), 1).startDate());
        }

        @Test
        void monthEnd() {
            assertEquals(LocalDate.of(2027, 2, 27), calc.calculate(LocalDate.of(2027, 1, 31), null, 1).endDate());
        }

        @Test
        void invalid() {
            assertThrows(IllegalArgumentException.class, () -> calc.calculate(today, null, 0));
            assertThrows(IllegalArgumentException.class, () -> calc.calculate(null, null, 1));
        }
    }

    @Nested
    class Write {

        JdbcTemplate jdbc;
        PaymentLogWriter writer;
        final UUID txId = UUID.randomUUID();

        @BeforeEach
        void setUp() {
            jdbc = mock(JdbcTemplate.class);
            writer = new PaymentLogWriter(jdbc, new ObjectMapper());
        }

        String details() {
            ArgumentCaptor<Object> c = ArgumentCaptor.forClass(Object.class);
            verify(jdbc).update(anyString(), eq(PaymentLogWriter.TYPE_IPN), eq(txId), c.capture());
            return (String) c.getValue();
        }

        @Test
        void writes() {
            writer.write(txId, PaymentLogWriter.TYPE_IPN, Map.of("vnp_TxnRef", "abc"), Map.of("RspCode", "00"), 200);
            String d = details();
            assertTrue(d.contains("\"vnp_TxnRef\":\"abc\"") && d.contains("\"RspCode\":\"00\"") && d.contains("\"httpStatus\":200"));
        }

        @Test
        void masksHash() {
            writer.write(txId, PaymentLogWriter.TYPE_IPN, Map.of("vnp_SecureHash", "abcdef1234567890".repeat(8)), null, 200);
            assertTrue(details().contains("\"vnp_SecureHash\":\"abcdef12…\""));
        }

        @Test
        void shortHash() {
            writer.write(txId, PaymentLogWriter.TYPE_IPN, Map.of("vnp_SecureHash", "abc"), null, 200);
            assertTrue(details().contains("\"vnp_SecureHash\":\"***\""));
        }

        @Test
        void nulls() {
            writer.write(txId, PaymentLogWriter.TYPE_IPN, null, null, null);
            assertTrue(details().contains("\"request\":{}"));
        }

        @Test
        void dbError() {
            when(jdbc.update(anyString(), any(), any(), any())).thenThrow(new RuntimeException("db"));
            assertDoesNotThrow(() -> writer.write(txId, PaymentLogWriter.TYPE_IPN, Map.of(), null, 200));
        }
    }

    @Nested
    class MembershipActivated {

        JavaMailSender sender;
        PaymentNotificationService service;
        final LocalDate start = LocalDate.of(2026, 12, 13);

        @BeforeEach
        void setUp() {
            sender = mock(JavaMailSender.class);
            when(sender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
            service = new PaymentNotificationService(sender, "kizunatutor@gmail.com");
        }

        MimeMessage sent() {
            ArgumentCaptor<MimeMessage> c = ArgumentCaptor.forClass(MimeMessage.class);
            verify(sender, timeout(3000)).send(c.capture());
            return c.getValue();
        }

        String body(MimeMessage m) throws Exception {
            Multipart inner = (Multipart) ((Multipart) m.getContent()).getBodyPart(0).getContent();
            return HtmlUtils.htmlUnescape((String) inner.getBodyPart(0).getContent());
        }

        @Test
        void sends() throws Exception {
            service.membershipActivatedAfterCommit("gs@kizuna.test", "Gia sư A", "Gói 1 tháng", start, start.plusMonths(1).minusDays(1), 199_000);
            MimeMessage m = sent();
            assertEquals("gs@kizuna.test", m.getAllRecipients()[0].toString());
            assertEquals("Kích hoạt gói hội viên thành công", m.getSubject());
        }

        @Test
        void body() throws Exception {
            service.membershipActivatedAfterCommit("gs@kizuna.test", "Gia sư A", "Gói 1 tháng", start, start.plusMonths(1).minusDays(1), 199_000);
            String b = body(sent());
            assertTrue(b.contains("Gói 1 tháng") && b.contains("13/12/2026 – 12/01/2027") && b.contains("199.000 đ"));
        }

        @Test
        void noName() throws Exception {
            service.membershipActivatedAfterCommit("gs@kizuna.test", null, "Gói", start, start, 10_000);
            assertTrue(body(sent()).contains("Xin chào bạn"));
        }

        @Test
        void noEmail() {
            service.membershipActivatedAfterCommit(" ", "A", "Gói", start, start, 10_000);
            verify(sender, after(300).never()).send(any(MimeMessage.class));
        }

        @Test
        void smtpDown() {
            doThrow(new MailSendException("SMTP down")).when(sender).send(any(MimeMessage.class));
            assertDoesNotThrow(() -> service.membershipActivatedAfterCommit("gs@kizuna.test", "A", "Gói", start, start, 10_000));
            verify(sender, timeout(3000)).send(any(MimeMessage.class));
        }
    }

    @Nested
    @SuppressWarnings("unchecked")
    class Run {

        JdbcTemplate jdbc;
        NotificationEvents events;
        MembershipExpiryService expiry;
        MembershipReminderScheduler job;
        final LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));

        @BeforeEach
        void setUp() {
            jdbc = mock(JdbcTemplate.class);
            events = mock(NotificationEvents.class);
            expiry = mock(MembershipExpiryService.class);
            job = new MembershipReminderScheduler(mock(DataSource.class), events, expiry);
            ReflectionTestUtils.setField(job, "jdbc", jdbc);
        }

        /** Câu 1 (gói quá hạn) trả ended; câu 2 (sắp hết hạn) trả expiring dựng từ mock ResultSet. */
        void data(List<UUID> ended, List<Object[]> expiring) {
            when(jdbc.query(startsWith("SELECT DISTINCT tutor_id"), any(RowMapper.class), any(Object[].class))).thenReturn((List) ended);
            when(jdbc.query(contains("HAVING"), any(RowMapper.class), any(Object[].class))).thenAnswer(inv -> {
                RowMapper<Object> mapper = inv.getArgument(1);
                java.util.ArrayList<Object> rows = new java.util.ArrayList<>();
                for (Object[] r : expiring) {
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("tutor_id", UUID.class)).thenReturn((UUID) r[0]);
                    when(rs.getObject("user_id", UUID.class)).thenReturn((UUID) r[1]);
                    when(rs.getObject("end_date", LocalDate.class)).thenReturn((LocalDate) r[2]);
                    rows.add(mapper.mapRow(rs, 0));
                }
                return rows;
            });
        }

        @Test
        void expires() {
            UUID a = UUID.randomUUID(), b = UUID.randomUUID();
            data(List.of(a, b), List.of());
            job.run();
            verify(expiry).refresh(a, today);
            verify(expiry).refresh(b, today);
        }

        @Test
        void reminds() {
            UUID t = UUID.randomUUID(), u = UUID.randomUUID();
            data(List.of(), List.<Object[]>of(new Object[]{t, u, today.plusDays(2)}));
            job.run();
            verify(events).publish(eq("membership:" + t + ":expiring:" + today.plusDays(2)), eq("PAYMENT"), eq("Gói hội viên sắp hết hạn"),
                    contains("(còn 2 ngày)"), eq("/tutor/membership"), eq(List.of(u)));
        }

        @Test
        void endsToday() {
            data(List.of(), List.<Object[]>of(new Object[]{UUID.randomUUID(), UUID.randomUUID(), today}));
            job.run();
            verify(events).publish(anyString(), anyString(), anyString(), contains("(hôm nay)"), anyString(), any());
        }

        @Test
        void nothing() {
            data(List.of(), List.of());
            job.run();
            verifyNoInteractions(expiry, events);
        }

        @Test
        void errors() {
            UUID a = UUID.randomUUID(), b = UUID.randomUUID();
            when(jdbc.query(startsWith("SELECT DISTINCT tutor_id"), any(RowMapper.class), any(Object[].class))).thenReturn((List) List.of(a, b));
            when(jdbc.query(contains("HAVING"), any(RowMapper.class), any(Object[].class))).thenThrow(new RuntimeException("db"));
            doThrow(new RuntimeException("x")).when(expiry).refresh(eq(a), any());
            assertDoesNotThrow(() -> job.run());
            verify(expiry).refresh(b, today);
        }
    }
}
