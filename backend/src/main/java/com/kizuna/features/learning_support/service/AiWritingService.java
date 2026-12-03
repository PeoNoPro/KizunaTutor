package com.kizuna.features.learning_support.service;

import com.kizuna.features.learning_support.dto.AiWritingCheckRequest;
import com.kizuna.features.learning_support.dto.AiWritingCheckResponse;

public interface AiWritingService {
    AiWritingCheckResponse checkWriting(AiWritingCheckRequest request);
}