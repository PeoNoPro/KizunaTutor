package com.kizuna.features.learning_support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kizuna.core.exception.BadRequestException;
import com.kizuna.core.exception.ServiceUnavailableException;
import com.kizuna.features.admin.service.SystemSettingService;
import com.kizuna.features.learning_support.dto.ReadingAnalysisRequest;
import com.kizuna.features.learning_support.dto.ReadingAnalysisResponse;
import com.kizuna.features.learning_support.service.impl.ReadingAssistantServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.*;

class ReadingAssistantServiceTest {

    private ReadingAssistantServiceImpl readingService;

    @BeforeEach
    void setUp() {
        SystemSettingService settings = Mockito.mock(SystemSettingService.class);
        Mockito.when(settings.aiChoice()).thenReturn(new SystemSettingService.AiChoice("GEMINI", "gemini-3.8-flash", "", ""));
        readingService = new ReadingAssistantServiceImpl(new ObjectMapper(), settings);
    }

    @Test
    @DisplayName("Không có API key trong DB -> Ném ServiceUnavailableException (HTTP 503), không trả bài giả lập và không lưu cache")
    void analyzeReading_whenApiKeyMissing_shouldThrowServiceUnavailable() {
        ReadingAnalysisRequest request = ReadingAnalysisRequest.builder()
                .text("日本語が上手になるように、毎朝NHKのニュースを聞くことにしています。")
                .targetJlpt("N3")
                .includeFurigana(true)
                .build();

        ServiceUnavailableException ex = assertThrows(ServiceUnavailableException.class,
                () -> readingService.analyzeReading(request));

        assertNotNull(ex.getMessage());
        assertFalse(ex.getMessage().isBlank());
    }

    @Test
    @DisplayName("Văn bản không có tiếng Nhật -> Chặn ngay bằng BadRequestException trước khi gọi AI")
    void analyzeReading_whenNonJapaneseText_shouldThrowBadRequest() {
        ReadingAnalysisRequest request = ReadingAnalysisRequest.builder()
                .text("Đây là đoạn văn hoàn toàn bằng tiếng Việt.")
                .targetJlpt("ALL")
                .build();

        assertThrows(BadRequestException.class, () -> readingService.analyzeReading(request));
    }

    @Test
    @DisplayName("Kiểm tra xử lý văn bản rỗng không bị ném exception")
    void testAnalyzeReading_EmptyText() {
        ReadingAnalysisRequest request = ReadingAnalysisRequest.builder()
                .text("   ")
                .targetJlpt("ALL")
                .build();

        ReadingAnalysisResponse response = readingService.analyzeReading(request);

        assertNotNull(response);
        assertEquals("", response.getOriginalText());
        assertTrue(response.getSentenceTranslations().isEmpty());
    }

    @Test
    @DisplayName("Deserialize JSON từ LLM có trường dư (kể cả trong comprehensionQuestions[]) không ném lỗi")
    void deserializeResponse_withUnknownOrRemovedFields_shouldIgnoreUnknownProperties() throws Exception {
        String llmJson = """
                {
                  "originalText": "毎日勉強します。",
                  "rubyHtml": "<ruby>毎日<rt>まいにち</rt></ruby><ruby>勉強<rt>べんきょう</rt></ruby>します。",
                  "overallSummary": "Học mỗi ngày.",
                  "fullTranslation": "Tôi học mỗi ngày.",
                  "estimatedLevel": "N5",
                  "sentenceTranslations": ["Tôi học mỗi ngày."],
                  "translations": ["Tôi học mỗi ngày."],
                  "comprehensionQuestions": [
                    {
                      "id": "q_0",
                      "question": "筆者は毎日何をしますか。",
                      "questionVi": "Tác giả làm gì mỗi ngày?",
                      "options": ["勉強します", "寝ます", "遊びます", "走ります"],
                      "optionsVi": ["Học", "Ngủ", "Chơi", "Chạy"],
                      "correctOptionIndex": 0,
                      "evidenceQuote": "毎日勉強します。",
                      "explanation": "Trong bài nêu rõ học mỗi ngày.",
                      "extraNestedField": "ignored"
                    }
                  ],
                  "detectedGrammars": [{"pattern": "〜ます"}],
                  "vocabularies": [{"kanji": "毎日", "reading": "まいにち"}],
                  "unexpectedField": true
                }
                """;

        ReadingAnalysisResponse parsed = new ObjectMapper().readValue(llmJson, ReadingAnalysisResponse.class);

        assertEquals("N5", parsed.getEstimatedLevel());
        assertEquals("Tôi học mỗi ngày.", parsed.getFullTranslation());
        assertEquals(1, parsed.getComprehensionQuestions().size());
    }

    @Test
    @DisplayName("Kiểm tra bóc tách trực tiếp bằng Google Gemini Online AI khi có GEMINI_API_KEY")
    void testAnalyzeReading_LiveGeminiOnline() {
        String liveKey = System.getenv("GEMINI_API_KEY");
        if (liveKey == null || liveKey.isBlank()) {
            return;
        }
        SystemSettingService liveSettings = Mockito.mock(SystemSettingService.class);
        Mockito.when(liveSettings.aiChoice()).thenReturn(new SystemSettingService.AiChoice("GEMINI", "gemini-flash-lite-latest", liveKey, ""));
        ReadingAssistantServiceImpl liveService = new ReadingAssistantServiceImpl(new ObjectMapper(), liveSettings);

        ReadingAnalysisRequest request = ReadingAnalysisRequest.builder()
                .text("先週の日曜日、私は友達と東京へ行きました。少し疲れましたが、とても楽しかったです。")
                .targetJlpt("ALL")
                .includeFurigana(true)
                .build();

        ReadingAnalysisResponse response = liveService.analyzeReading(request);

        assertNotNull(response);
        assertNotNull(response.getRubyHtml());
        assertTrue(response.getRubyHtml().contains("<ruby>"));
        assertFalse(response.getSentenceTranslations().isEmpty());
    }
}
