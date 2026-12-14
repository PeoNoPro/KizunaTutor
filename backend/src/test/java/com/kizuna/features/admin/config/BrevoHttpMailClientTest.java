package com.kizuna.features.admin.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.Flow;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BrevoHttpMailClientTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @SuppressWarnings("unchecked")
    private static HttpResponse<String> mockResponse(int status, String body) {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        return response;
    }

    private static String readBody(HttpRequest request) {
        StringBuilder sb = new StringBuilder();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(ByteBuffer item) {
                sb.append(StandardCharsets.UTF_8.decode(item));
            }

            @Override
            public void onError(Throwable throwable) {
                throw new RuntimeException(throwable);
            }

            @Override
            public void onComplete() {
            }
        });
        return sb.toString();
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsMimeMultipartHtmlEmailToBrevoEndpoint() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> resp = mockResponse(201, "{\"messageId\":\"<abc@brevo>\"}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(resp);

        var client = new BrevoHttpMailClient(
                "test-key",
                "fallback@kizuna.test",
                "KizunaTutor",
                BrevoHttpMailClient.DEFAULT_ENDPOINT,
                httpClient,
                OBJECT_MAPPER
        );

        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setFrom("no-reply@kizuna.test", "KizunaTutor");
        helper.setTo("learner@test.invalid");
        helper.setSubject("OTP Code");
        helper.setText("<p>OTP: <strong>123456</strong></p>", true);

        client.send(message);

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        HttpRequest req = captor.getValue();

        assertEquals(URI.create("https://api.brevo.com/v3/smtp/email"), req.uri());
        assertEquals("POST", req.method());
        assertEquals("test-key", req.headers().firstValue("api-key").orElse(null));

        JsonNode json = OBJECT_MAPPER.readTree(readBody(req));
        assertEquals("no-reply@kizuna.test", json.path("sender").path("email").asText());
        assertEquals("KizunaTutor", json.path("sender").path("name").asText());
        assertEquals("learner@test.invalid", json.path("to").get(0).path("email").asText());
        assertEquals("OTP Code", json.path("subject").asText());
        assertTrue(json.path("htmlContent").asText().contains("123456"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsSimpleMailMessageAsTextContent() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> resp = mockResponse(201, "{}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(resp);

        var client = new BrevoHttpMailClient(
                "test-key",
                "fallback@kizuna.test",
                "KizunaTutor",
                BrevoHttpMailClient.DEFAULT_ENDPOINT,
                httpClient,
                OBJECT_MAPPER
        );

        SimpleMailMessage simple = new SimpleMailMessage();
        simple.setFrom("sender@kizuna.test");
        simple.setTo("learner@test.invalid");
        simple.setSubject("Hello");
        simple.setText("Plain text OTP 654321");

        client.send(simple);

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        JsonNode json = OBJECT_MAPPER.readTree(readBody(captor.getValue()));

        assertEquals("sender@kizuna.test", json.path("sender").path("email").asText());
        assertEquals("learner@test.invalid", json.path("to").get(0).path("email").asText());
        assertEquals("Plain text OTP 654321", json.path("textContent").asText());
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallsBackToDefaultSenderWhenFromIsMissing() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> resp = mockResponse(201, "{}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(resp);

        var client = new BrevoHttpMailClient(
                "test-key",
                "fallback@kizuna.test",
                "KizunaTutor",
                BrevoHttpMailClient.DEFAULT_ENDPOINT,
                httpClient,
                OBJECT_MAPPER
        );

        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        message.setRecipients(jakarta.mail.Message.RecipientType.TO, "learner@test.invalid");
        message.setSubject("No From");
        message.setText("Body");

        client.send(message);

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        JsonNode json = OBJECT_MAPPER.readTree(readBody(captor.getValue()));

        assertEquals("fallback@kizuna.test", json.path("sender").path("email").asText());
        assertEquals("KizunaTutor", json.path("sender").path("name").asText());
    }

    @Test
    @SuppressWarnings("unchecked")
    void throwsMailSendExceptionOnHttpError() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> resp = mockResponse(401, "{\"code\":\"unauthorized\",\"message\":\"Key not found\"}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(resp);

        var client = new BrevoHttpMailClient(
                "test-key",
                "fallback@kizuna.test",
                "KizunaTutor",
                BrevoHttpMailClient.DEFAULT_ENDPOINT,
                httpClient,
                OBJECT_MAPPER
        );

        SimpleMailMessage simple = new SimpleMailMessage();
        simple.setTo("learner@test.invalid");
        simple.setSubject("Test");
        simple.setText("Body");

        MailSendException ex = assertThrows(MailSendException.class, () -> client.send(simple));
        assertTrue(ex.getMessage().contains("401"));
        assertFalse(ex.getMessage().contains("test-key"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void parsesRfc2822DisplayNameInSimpleMailMessage() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> resp = mockResponse(201, "{}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(resp);

        var client = new BrevoHttpMailClient(
                "test-key",
                "fallback@kizuna.test",
                "KizunaTutor",
                BrevoHttpMailClient.DEFAULT_ENDPOINT,
                httpClient,
                OBJECT_MAPPER
        );

        SimpleMailMessage simple = new SimpleMailMessage();
        simple.setFrom("KizunaTutor <no-reply@kizuna.test>");
        simple.setTo("Learner <learner@test.invalid>");
        simple.setSubject("Notification");
        simple.setText("Hello");

        client.send(simple);

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        JsonNode json = OBJECT_MAPPER.readTree(readBody(captor.getValue()));

        assertEquals("no-reply@kizuna.test", json.path("sender").path("email").asText());
        assertEquals("KizunaTutor", json.path("sender").path("name").asText());
        assertEquals("learner@test.invalid", json.path("to").get(0).path("email").asText());
    }

    @Test
    void throwsMailSendExceptionWhenSenderEmailIsBlank() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        var client = new BrevoHttpMailClient(
                "test-key",
                "",
                "KizunaTutor",
                BrevoHttpMailClient.DEFAULT_ENDPOINT,
                httpClient,
                OBJECT_MAPPER
        );

        SimpleMailMessage simple = new SimpleMailMessage();
        simple.setTo("learner@test.invalid");
        simple.setSubject("Test");
        simple.setText("Body");

        MailSendException ex = assertThrows(MailSendException.class, () -> client.send(simple));
        assertTrue(ex.getMessage().contains("MAIL_SENDER_EMAIL"));
        verifyNoInteractions(httpClient);
    }
}
