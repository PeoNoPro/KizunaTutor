package com.kizuna.features.practice.service;

import com.kizuna.features.practice.dto.PracticeMediaResponse;

import java.util.UUID;

/** FE-13: phát file nghe / ảnh qua đường dẫn đã ký. */
public interface PracticeMediaService {

    /** Kiểm chữ ký và hạn của đường dẫn rồi trả file; sai hoặc hết hạn thì báo 403. */
    PracticeMediaResponse open(UUID fileId, long exp, String sig);
}
