package com.kizuna.features.learning_support.service;

import com.kizuna.core.entity.User;
import com.kizuna.features.learning_support.dto.AiWritingCheckRequest;
import com.kizuna.features.learning_support.dto.AiWritingCheckResponse;

public interface AiWritingService {
    default AiWritingCheckResponse checkWriting(AiWritingCheckRequest request) {
        return checkWriting(request, null);
    }

    AiWritingCheckResponse checkWriting(AiWritingCheckRequest request, User user);
}