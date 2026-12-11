package com.kizuna.features.auth;

import com.kizuna.core.exception.ServiceUnavailableException;
import com.kizuna.features.auth.service.impl.EmailServiceImpl;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmailServiceImplTest {

    @Test
    void throwsServiceUnavailableWhenMailSenderFails() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("SMTP timeout")).when(mailSender).send(any(MimeMessage.class));

        EmailServiceImpl emailService = new EmailServiceImpl(mailSender);
        ReflectionTestUtils.setField(emailService, "senderEmail", "no-reply@kizuna.test");
        ReflectionTestUtils.setField(emailService, "senderName", "KizunaTutor");

        ServiceUnavailableException ex = assertThrows(
                ServiceUnavailableException.class,
                () -> emailService.sendRegistrationOtpEmail("learner@test.com", "Nguyen Van A", "123456")
        );
        assertTrue(ex.getMessage().contains("OTP"));
    }

    @Test
    void sendsMimeMessageSuccessfully() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));

        EmailServiceImpl emailService = new EmailServiceImpl(mailSender);
        ReflectionTestUtils.setField(emailService, "senderEmail", "no-reply@kizuna.test");
        ReflectionTestUtils.setField(emailService, "senderName", "KizunaTutor");

        emailService.sendRegistrationOtpEmail("learner@test.com", "Nguyen Van A", "123456");

        verify(mailSender, times(1)).send(any(MimeMessage.class));
    }
}
