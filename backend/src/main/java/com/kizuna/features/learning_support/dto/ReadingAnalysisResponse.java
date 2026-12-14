package com.kizuna.features.learning_support.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class ReadingAnalysisResponse {
    /** Văn bản gốc người dùng nhập */
    private String originalText;

    /** Văn bản đã gắn thẻ Ruby HTML (<ruby>漢字<rt>かんじ</rt></ruby>) */
    @com.fasterxml.jackson.annotation.JsonAlias({"ruby_html", "ruby", "furiganaHtml", "furigana_html", "furigana"})
    private String rubyHtml;

    /** Tóm tắt / Ý chính của đoạn văn bằng tiếng Việt */
    private String overallSummary;

    /** Cấp độ ước tính của toàn bài (N5 - N1) */
    private String estimatedLevel;

    /** Nhà cung cấp AI và model đã phân tích */
    private String provider;
    private String model;
    private boolean fallback;

    /** Danh sách câu hỏi Đọc hiểu (Dokkai) trắc nghiệm kiểm tra mức độ thấu hiểu */
    @Builder.Default
    private List<ReadingComprehensionQuestionDto> comprehensionQuestions = new ArrayList<>();

    /** Bản dịch toàn văn đoạn văn bản bằng tiếng Việt */
    private String fullTranslation;

    /** Các câu dịch tham khảo từng câu */
    @Builder.Default
    private List<String> sentenceTranslations = new ArrayList<>();
}
