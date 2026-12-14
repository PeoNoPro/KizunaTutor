package com.kizuna.features.practice.service;

import java.util.Map;
import java.util.UUID;

/** FE-13: Luyện đề của học viên — chọn đề, làm bài, nộp bài và xem lịch sử. */
public interface PracticeLearnerService {

    /** Dữ liệu cho hộp chọn: mỗi cấp độ có những đề nào và bao nhiêu câu từng phần. */
    Map<String, Object> options();

    Map<String, Object> start(UUID learner, Map<String, Object> body);

    Map<String, Object> attempt(UUID learner, UUID attemptId);

    Map<String, Object> answer(UUID learner, UUID attemptId, UUID questionId, Map<String, Object> body);

    Map<String, Object> submit(UUID learner, UUID attemptId);

    Map<String, Object> history(UUID learner, int page, int size);
}
