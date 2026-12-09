package com.kizuna.features.learning_support.service;

import com.kizuna.core.entity.User;
import com.kizuna.features.learning_support.dto.ReadingAnalysisRequest;
import com.kizuna.features.learning_support.dto.ReadingAnalysisResponse;

public interface ReadingAssistantService {
    /**
     * Phân tích, bóc tách cấu trúc ngữ pháp, từ vựng và furigana cho đoạn văn bản tiếng Nhật.
     */
    default ReadingAnalysisResponse analyzeReading(ReadingAnalysisRequest request) {
        return analyzeReading(request, null);
    }

    ReadingAnalysisResponse analyzeReading(ReadingAnalysisRequest request, User user);
}
