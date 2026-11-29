package com.kizuna.features.admin.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

/**
 * Điểm DUY NHẤT trong phần cấu hình hệ thống gửi yêu cầu tới nhà cung cấp AI.
 * Giữ địa chỉ API (Gemini, OpenAI, dịch vụ chuẩn OpenAI) và cách ghép yêu cầu/đọc câu trả lời;
 * nơi dùng chỉ truyền nhà cung cấp, model, key (đọc từ DB) và câu hỏi, không tự ghép URL hay gọi HTTP.
 *
 * <p>Lỗi HTTP ({@link org.springframework.web.client.HttpStatusCodeException}) và lỗi kết nối
 * ({@link org.springframework.web.client.ResourceAccessException}) được ném nguyên để nơi gọi báo lý do cho người dùng.
 * Không ghi API key ra log.
 */
@Component
public class AiGateway {
    public static final String GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
    public static final String OPENAI_BASE_URL = "https://api.openai.com/v1";

    private final ObjectMapper mapper = new ObjectMapper();

    /** Một lần hỏi AI: nhà cung cấp (GEMINI, OPENAI, CUSTOM), model, key, địa chỉ (chỉ dùng cho OPENAI/CUSTOM). */
    public record AiRequest(String provider, String model, String apiKey, String baseUrl, String prompt, int maxTokens) {
        @Override public String toString() {return "AiRequest[provider=" + provider + ", model=" + model + ", baseUrl=" + baseUrl + "]";}
    }

    /** Gửi câu hỏi và trả về phần chữ AI trả lời (rỗng nếu AI không có nội dung). */
    public String ask(AiRequest request, int connectTimeoutMs, int readTimeoutMs) throws Exception {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        var rest = new RestTemplate(factory);
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if ("GEMINI".equals(request.provider())) {
            headers.set("x-goog-api-key", request.apiKey());
            var body = Map.of("contents", List.of(Map.of("parts", List.of(Map.of("text", request.prompt())))));
            var response = rest.postForEntity(GEMINI_BASE_URL + "/models/" + request.model() + ":generateContent",
                    new HttpEntity<>(body, headers), String.class);
            return mapper.readTree(response.getBody()).path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
        }
        headers.setBearerAuth(request.apiKey());
        var body = Map.of("model", request.model(), "messages", List.of(Map.of("role", "user", "content", request.prompt())),
                "max_tokens", request.maxTokens());
        var base = request.baseUrl() == null || request.baseUrl().isBlank() ? OPENAI_BASE_URL : request.baseUrl().replaceAll("/+$", "");
        var response = rest.postForEntity(base + "/chat/completions", new HttpEntity<>(body, headers), String.class);
        return mapper.readTree(response.getBody()).path("choices").path(0).path("message").path("content").asText("");
    }
}
