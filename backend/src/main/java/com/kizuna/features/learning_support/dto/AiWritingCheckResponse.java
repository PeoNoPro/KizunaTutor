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
public class AiWritingCheckResponse {
    private String originalText;
    private String correctedText;
    private int score; // 0 - 100
    private String ratingBadge;
    private String overallComment;

    private String provider;
    private String model;
    private boolean fallback;

    @Builder.Default
    private List<AiWritingErrorItemDto> errors = new ArrayList<>();
}
