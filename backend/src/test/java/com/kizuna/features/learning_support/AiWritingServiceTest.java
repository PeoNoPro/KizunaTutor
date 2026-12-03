package com.kizuna.features.learning_support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.ServiceUnavailableException;
import com.kizuna.features.admin.service.SystemSettingService;
import com.kizuna.features.learning_support.dto.AiWritingCheckRequest;
import com.kizuna.features.learning_support.dto.AiWritingCheckResponse;
import com.kizuna.features.learning_support.service.impl.AiWritingServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.*;

class AiWritingServiceTest {

    private AiWritingServiceImpl aiWritingService;

    @BeforeEach
    void setUp() {
        SystemSettingService settings = Mockito.mock(SystemSettingService.class);
        Mockito.when(settings.aiChoice()).thenReturn(new SystemSettingService.AiChoice("GEMINI", "gemini-2.5-flash", "", ""));
        aiWritingService = new AiWritingServiceImpl(new ObjectMapper(), settings);
    }

    @Test
    @DisplayName("Không có API key trong DB -> Ném ServiceUnavailableException (HTTP 503), không trả điểm giả lập")
    void checkWriting_whenApiKeyMissing_shouldThrowServiceUnavailable() {
        AiWritingCheckRequest request = AiWritingCheckRequest.builder()
                .text("私は昨日寿司を食べました。")
                .jlptLevel("N5")
                .formality("POLITE")
                .build();

        ServiceUnavailableException ex = assertThrows(ServiceUnavailableException.class,
                () -> aiWritingService.checkWriting(request));

        assertNotNull(ex.getMessage());
        assertFalse(ex.getMessage().isBlank());
    }

    @Test
    @DisplayName("UTCID03 (Abnormal): Văn bản rỗng / khoảng trắng -> Trả điểm 0 và thông báo yêu cầu nhập bài")
    void checkWriting_whenBlankOrEmptyText_shouldReturnScoreZero() {
        AiWritingCheckRequest request = AiWritingCheckRequest.builder()
                .text("   ")
                .jlptLevel("N5")
                .formality("POLITE")
                .build();

        AiWritingCheckResponse response = aiWritingService.checkWriting(request);

        assertNotNull(response);
        assertEquals(0, response.getScore());
        assertTrue(response.getErrors().isEmpty());
        assertEquals("Vui lòng nhập văn bản tiếng Nhật cần đánh giá.", response.getOverallComment());
    }

    @Test
    @DisplayName("UTCID04 (Negative): Nhập linh tinh không có nghĩa (gibberish/keyboard smash) -> Điểm 0, phát cảnh báo nội dung vô nghĩa")
    void testGibberishInput_shouldReturnZeroScoreAndWarning() {
        AiWritingCheckRequest request = AiWritingCheckRequest.builder()
                .text("asdfghjk")
                .jlptLevel("N5")
                .formality("POLITE")
                .build();

        AiWritingCheckResponse response = aiWritingService.checkWriting(request);

        assertNotNull(response);
        assertEquals(0, response.getScore());
        assertTrue(response.getRatingBadge().contains("Cảnh báo") || response.getRatingBadge().contains("vô nghĩa"));
        assertTrue(response.getOverallComment().contains("Cảnh báo") || response.getOverallComment().contains("vô nghĩa"));
        assertFalse(response.getErrors().isEmpty());
        assertEquals("Nội dung vô nghĩa", response.getErrors().get(0).getErrorType());
    }

    @Test
    @DisplayName("UTCID05 (Negative): Nhập văn bản không phải tiếng Nhật (tiếng Việt/tiếng Anh) -> Chặn trước khi gọi AI và trả nhắc nhở")
    void testNonJapaneseInput_shouldReturnReminderAndLowScore() {
        AiWritingCheckRequest request = AiWritingCheckRequest.builder()
                .text("Tôi là sinh viên đại học.")
                .jlptLevel("N5")
                .formality("POLITE")
                .build();

        AiWritingCheckResponse response = aiWritingService.checkWriting(request);

        assertNotNull(response);
        assertTrue(response.getScore() <= 20, "Điểm khi không nhập tiếng Nhật phải <= 20");
        assertTrue(response.getRatingBadge().contains("tiếng Nhật") || response.getRatingBadge().contains("ngôn ngữ"));
        assertTrue(response.getOverallComment().contains("Nhắc nhở") || response.getOverallComment().contains("tiếng Nhật"));
        assertFalse(response.getErrors().isEmpty());
        assertEquals("Ngôn ngữ chưa phù hợp", response.getErrors().get(0).getErrorType());
    }

    @Test
    @DisplayName("Deserialize JSON từ LLM chứa trường dư (kể cả trong errors[]) không ném lỗi")
    void deserializeResponse_withUnknownOrRemovedFields_shouldIgnoreUnknownProperties() throws Exception {
        String llmJson = """
                {
                  "correctedText": "私は学校へ行きます。",
                  "score": 92,
                  "ratingBadge": "Tự nhiên xuất sắc",
                  "overallComment": "Rất tốt.",
                  "errors": [
                    {
                      "errorType": "Trợ từ",
                      "originalFragment": "わ",
                      "correctedFragment": "は",
                      "explanation": "Dùng は cho chủ ngữ",
                      "extraNestedField": "ignored"
                    }
                  ],
                  "suggestedVocabulary": [{"word": "表現", "reading": "ひょうげん", "meaning": "Biểu đạt"}],
                  "nativeAlternatives": ["学校へ行きます。"],
                  "unexpectedLlmField": "extra"
                }
                """;

        AiWritingCheckResponse parsed = new ObjectMapper().readValue(llmJson, AiWritingCheckResponse.class);

        assertEquals("私は学校へ行きます。", parsed.getCorrectedText());
        assertEquals(92, parsed.getScore());
        assertEquals(1, parsed.getErrors().size());
    }
}
