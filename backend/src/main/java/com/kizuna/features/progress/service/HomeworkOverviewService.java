package com.kizuna.features.progress.service;

import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.progress.dto.HomeworkClassResponse;

import java.util.List;

/** Bài tập (nộp tệp + làm trực tiếp) của mọi lớp đã mở của người gọi trong MỘT lần gọi. */
public interface HomeworkOverviewService {

    List<HomeworkClassResponse> listAll(CurrentActor actor);
}
