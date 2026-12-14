package com.kizuna.features.admin.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Gửi email qua Brevo Transactional Email HTTPS API (cổng 443) để hoạt động trên các nền tảng chặn SMTP như Railway.
 */
public class BrevoHttpMailClient {

    public static final String DEFAULT_ENDPOINT = "https://api.brevo.com/v3/smtp/email";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final String apiKey;
    private final String defaultSenderEmail;
    private final String defaultSenderName;
    private final URI endpoint;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public BrevoHttpMailClient(String apiKey, String defaultSenderEmail, String defaultSenderName) {
        this(
                apiKey,
                defaultSenderEmail,
                defaultSenderName,
                DEFAULT_ENDPOINT,
                HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build(),
                new ObjectMapper()
        );
    }

    public BrevoHttpMailClient(String apiKey,
                               String defaultSenderEmail,
                               String defaultSenderName,
                               String endpoint,
                               HttpClient httpClient,
                               ObjectMapper objectMapper) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.defaultSenderEmail = defaultSenderEmail == null ? "" : defaultSenderEmail.trim();
        this.defaultSenderName = (defaultSenderName == null || defaultSenderName.isBlank()) ? "KizunaTutor" : defaultSenderName;
        this.endpoint = URI.create(endpoint);
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    public void send(MimeMessage... mimeMessages) throws MailException {
        if (mimeMessages == null) return;
        for (MimeMessage message : mimeMessages) {
            sendPayload(buildMimePayload(message));
        }
    }

    public void send(SimpleMailMessage... simpleMessages) throws MailException {
        if (simpleMessages == null) return;
        for (SimpleMailMessage message : simpleMessages) {
            sendPayload(buildSimplePayload(message));
        }
    }

    private void sendPayload(Map<String, Object> payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(REQUEST_TIMEOUT)
                    .header("accept", "application/json")
                    .header("content-type", "application/json")
                    .header("api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new MailSendException("Brevo HTTP API trả về lỗi " + response.statusCode() + ": " + summarizeBody(response.body()));
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new MailSendException("Gửi email qua Brevo HTTP API bị gián đoạn", ex);
        } catch (IOException ex) {
            throw new MailSendException("Không thể kết nối Brevo HTTP API: " + ex.getMessage(), ex);
        }
    }

    private Map<String, Object> buildMimePayload(MimeMessage message) {
        try {
            message.saveChanges();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("sender", extractSender(message.getFrom()));
            addRecipients(payload, "to", message.getRecipients(Message.RecipientType.TO));
            addRecipients(payload, "cc", message.getRecipients(Message.RecipientType.CC));
            addRecipients(payload, "bcc", message.getRecipients(Message.RecipientType.BCC));
            if (message.getSubject() != null) {
                payload.put("subject", message.getSubject());
            }

            BodyContent body = new BodyContent();
            extractContent(message, body);
            if (body.html != null && !body.html.isBlank()) {
                payload.put("htmlContent", body.html);
            }
            if (body.text != null && !body.text.isBlank()) {
                payload.put("textContent", body.text);
            }
            if (!payload.containsKey("htmlContent") && !payload.containsKey("textContent")) {
                payload.put("textContent", "");
            }
            return payload;
        } catch (MessagingException | IOException ex) {
            throw new MailSendException("Không thể đọc nội dung MimeMessage để gửi qua Brevo API", ex);
        }
    }

    private Map<String, Object> buildSimplePayload(SimpleMailMessage message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sender", extractSimpleSender(message.getFrom()));
        addSimpleRecipients(payload, "to", message.getTo());
        addSimpleRecipients(payload, "cc", message.getCc());
        addSimpleRecipients(payload, "bcc", message.getBcc());
        if (message.getSubject() != null) {
            payload.put("subject", message.getSubject());
        }
        payload.put("textContent", message.getText() == null ? "" : message.getText());
        return payload;
    }

    private Map<String, String> extractSimpleSender(String rawFrom) {
        if (rawFrom != null && !rawFrom.isBlank()) {
            try {
                InternetAddress[] parsed = InternetAddress.parse(rawFrom.trim(), false);
                if (parsed.length > 0 && parsed[0].getAddress() != null && !parsed[0].getAddress().isBlank()) {
                    String name = (parsed[0].getPersonal() != null && !parsed[0].getPersonal().isBlank())
                            ? parsed[0].getPersonal()
                            : defaultSenderName;
                    return senderMap(parsed[0].getAddress().trim(), name);
                }
            } catch (MessagingException ignored) {
                return senderMap(rawFrom.trim(), defaultSenderName);
            }
        }
        return senderMap(defaultSenderEmail, defaultSenderName);
    }

    private Map<String, String> extractSender(Address[] from) {
        if (from != null && from.length > 0 && from[0] instanceof InternetAddress address && address.getAddress() != null && !address.getAddress().isBlank()) {
            String name = (address.getPersonal() != null && !address.getPersonal().isBlank())
                    ? address.getPersonal()
                    : defaultSenderName;
            return senderMap(address.getAddress().trim(), name);
        }
        return senderMap(defaultSenderEmail, defaultSenderName);
    }

    private static Map<String, String> senderMap(String email, String name) {
        if (email == null || email.isBlank()) {
            throw new MailSendException("Thiếu địa chỉ email người gửi (MAIL_SENDER_EMAIL hoặc MAIL_USERNAME) để gửi qua Brevo API");
        }
        Map<String, String> sender = new LinkedHashMap<>();
        sender.put("email", email);
        if (name != null && !name.isBlank()) {
            sender.put("name", name);
        }
        return sender;
    }

    private static void addRecipients(Map<String, Object> payload, String key, Address[] addresses) {
        if (addresses == null || addresses.length == 0) return;
        List<Map<String, String>> list = new ArrayList<>(addresses.length);
        for (Address address : addresses) {
            if (address instanceof InternetAddress ia && ia.getAddress() != null && !ia.getAddress().isBlank()) {
                list.add(Map.of("email", ia.getAddress().trim()));
            }
        }
        if (!list.isEmpty()) {
            payload.put(key, list);
        }
    }

    private static void addSimpleRecipients(Map<String, Object> payload, String key, String[] addresses) {
        if (addresses == null || addresses.length == 0) return;
        List<Map<String, String>> list = new ArrayList<>(addresses.length);
        for (String raw : addresses) {
            if (raw == null || raw.isBlank()) continue;
            try {
                for (InternetAddress ia : InternetAddress.parse(raw.trim(), false)) {
                    if (ia.getAddress() != null && !ia.getAddress().isBlank()) {
                        list.add(Map.of("email", ia.getAddress().trim()));
                    }
                }
            } catch (MessagingException ignored) {
                list.add(Map.of("email", raw.trim()));
            }
        }
        if (!list.isEmpty()) {
            payload.put(key, list);
        }
    }

    private static void extractContent(Part part, BodyContent body) throws MessagingException, IOException {
        if (part.isMimeType("text/html")) {
            Object content = part.getContent();
            if (content != null && body.html == null) {
                body.html = content.toString();
            }
            return;
        }
        if (part.isMimeType("text/plain")) {
            Object content = part.getContent();
            if (content != null && body.text == null) {
                body.text = content.toString();
            }
            return;
        }
        if (part.isMimeType("multipart/*")) {
            Object content = part.getContent();
            if (content instanceof Multipart multipart) {
                for (int i = 0; i < multipart.getCount(); i++) {
                    extractContent(multipart.getBodyPart(i), body);
                }
            }
            return;
        }
        Object content = part.getContent();
        if (content instanceof String text && body.text == null) {
            body.text = text;
        }
    }

    private static String summarizeBody(String body) {
        if (body == null || body.isBlank()) return "(empty)";
        return body.length() > 300 ? body.substring(0, 300) + "..." : body;
    }

    private static final class BodyContent {
        String html;
        String text;
    }
}
