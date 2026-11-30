package com.kizuna.features.practice.service.impl;

import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.practice.dto.PracticeMediaResponse;
import com.kizuna.features.practice.repository.PracticeFileRepository;
import com.kizuna.features.practice.service.PracticeFileStorage;
import com.kizuna.features.practice.service.PracticeMediaService;
import com.kizuna.features.practice.util.PracticeMediaTokens;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PracticeMediaServiceImpl implements PracticeMediaService {
    private final PracticeFileRepository files;
    private final PracticeFileStorage storage;
    private final PracticeMediaTokens tokens;

    @Override
    public PracticeMediaResponse open(UUID fileId, long exp, String sig) {
        if (!tokens.valid(fileId, exp, sig)) throw new BusinessException(403, "Đường dẫn tệp đã hết hạn. Vui lòng tải lại trang.");
        var file = files.findById(fileId).orElseThrow(BusinessException::missing);
        String key = String.valueOf(file.get("storage_key"));
        // Có kho đám mây: trình duyệt tải thẳng từ kho (vẫn tua được), backend không đẩy dữ liệu.
        var direct = storage.directUrl(key);
        if (direct.isPresent()) return new PracticeMediaResponse(URI.create(direct.get()), null, null);
        return new PracticeMediaResponse(null, String.valueOf(file.get("content_type")), storage.load(key));
    }
}
